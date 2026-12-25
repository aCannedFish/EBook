#!/usr/bin/env python3
"""初始化 Milvus `book_vectors` 集合（HNSW + COSINE），并将书城 MySQL 图书向量化入库。"""
from __future__ import annotations

import argparse
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request
from urllib.request import ProxyHandler, build_opener

DIRECT_HTTP = build_opener(ProxyHandler({}))
COLLECTION = "book_vectors"
DIMENSION = 512
BATCH_SIZE = 32


def post_json(url: str, payload: dict, timeout: int = 30) -> dict:
    """直连本机 HTTP/REST 接口（绕过环境代理），返回解析后的 JSON。"""
    req = urllib.request.Request(
        url,
        data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with DIRECT_HTTP.open(req, timeout=timeout) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as err:
        detail = err.read().decode("utf-8", errors="replace")[:300]
        raise RuntimeError(f"HTTP {err.code} 调用 {url} 失败: {detail}") from err


def milvus_call(base_url: str, path: str, payload: dict) -> dict:
    """调用 Milvus RESTful API v2 并校验返回码。"""
    result = post_json(base_url.rstrip("/") + path, payload)
    if result.get("code", 0) != 0:
        raise RuntimeError(f"Milvus {path} 返回错误: {result}")
    return result


def fetch_mysql_books() -> list[dict]:
    """从书城 MySQL 容器读取全量图书（使用 JSON_OBJECT 避免文本换行导致切分错位）。"""
    sql = (
        "SELECT JSON_OBJECT('book_id', id, 'title', title, 'author', author, "
        "'category', category, 'price', price, 'description', description) "
        "FROM ebook_backend.books ORDER BY id;"
    )
    proc = subprocess.run(
        [
            "docker", "exec", "-i", "ebook-mysql-integrated",
            "mysql", "-uroot", "-proot", "--default-character-set=utf8mb4", "-N", "-s",
        ],
        input=sql,
        text=True,
        capture_output=True,
        check=True,
    )
    books = []
    for line in proc.stdout.splitlines():
        line = line.strip()
        if line:
            books.append(json.loads(line))
    return books


def ensure_collection(milvus_url: str, force: bool = False) -> None:
    """创建 book_vectors 集合并配置 HNSW + COSINE 向量索引。"""
    has_resp = milvus_call(milvus_url, "/v2/vectordb/collections/has", {"collectionName": COLLECTION})
    exists = bool((has_resp.get("data") or {}).get("has"))
    if exists and force:
        milvus_call(milvus_url, "/v2/vectordb/collections/drop", {"collectionName": COLLECTION})
        exists = False
    if not exists:
        milvus_call(
            milvus_url,
            "/v2/vectordb/collections/create",
            {
                "collectionName": COLLECTION,
                "schema": {
                    "autoId": False,
                    "enableDynamicField": False,
                    "fields": [
                        {"fieldName": "book_id", "dataType": "Int64", "isPrimary": True},
                        {
                            "fieldName": "title",
                            "dataType": "VarChar",
                            "elementTypeParams": {"max_length": "256"},
                        },
                        {
                            "fieldName": "category",
                            "dataType": "VarChar",
                            "elementTypeParams": {"max_length": "128"},
                        },
                        {"fieldName": "price", "dataType": "Int32"},
                        {
                            "fieldName": "embedding",
                            "dataType": "FloatVector",
                            "elementTypeParams": {"dim": str(DIMENSION)},
                        },
                    ],
                },
                "indexParams": [
                    {
                        "fieldName": "embedding",
                        "indexName": "idx_embedding_hnsw",
                        "metricType": "COSINE",
                        "indexType": "HNSW",
                        "params": {"M": 16, "efConstruction": 200},
                    }
                ],
            },
        )
    milvus_call(milvus_url, "/v2/vectordb/collections/load", {"collectionName": COLLECTION})
    wait_collection_loaded(milvus_url)


def wait_collection_loaded(milvus_url: str, timeout: int = 60) -> None:
    """等待 Milvus 集合真正进入 LoadStateLoaded 状态。"""
    deadline = time.monotonic() + timeout
    last_state = ""
    while time.monotonic() < deadline:
        resp = milvus_call(
            milvus_url,
            "/v2/vectordb/collections/get_load_state",
            {"collectionName": COLLECTION},
        )
        last_state = str((resp.get("data") or {}).get("loadState", ""))
        if last_state == "LoadStateLoaded":
            return
        time.sleep(1)
    raise RuntimeError(f"等待 Milvus 集合 {COLLECTION} 加载超时，最后状态: {last_state}")


def count_entities(milvus_url: str, timeout: int = 60) -> int:
    """查询当前集合中已加载的图书向量数量；冷启动时容忍瞬态 timetick 延迟并重试。"""
    retryable = ("Timestamp lag too large", "not loaded", "channel not found", "timetick")
    deadline = time.monotonic() + timeout
    while True:
        try:
            resp = milvus_call(
                milvus_url,
                "/v2/vectordb/entities/query",
                {
                    "collectionName": COLLECTION,
                    "filter": "book_id > 0",
                    "outputFields": ["count(*)"],
                    "consistencyLevel": "Eventually",
                },
            )
            rows = resp.get("data") or []
            return int(rows[0].get("count(*)", 0)) if rows else 0
        except RuntimeError as exc:
            message = str(exc)
            if any(marker in message for marker in retryable) and time.monotonic() < deadline:
                time.sleep(1)
                continue
            raise


def embed_texts(embedding_url: str, texts: list[str]) -> list[list[float]]:
    """调用本地或远程 OpenAI 兼容 /v1/embeddings 生成 512 维语义向量。"""
    resp = post_json(
        embedding_url,
        {"model": "BAAI/bge-small-zh-v1.5", "input": texts},
        timeout=120,
    )
    items = sorted(resp.get("data") or [], key=lambda item: item.get("index", 0))
    return [list(item["embedding"]) for item in items]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--milvus-url", default="http://127.0.0.1:19530")
    parser.add_argument("--embedding-url", default="http://127.0.0.1:8000/v1/embeddings")
    parser.add_argument("--if-empty", action="store_true", help="集合已有 >= 10 条数据时跳过重新向量化")
    parser.add_argument("--force", action="store_true", help="删除并重建集合后重新全量入库")
    args = parser.parse_args()

    ensure_collection(args.milvus_url, force=args.force)
    current_count = count_entities(args.milvus_url)
    if args.if_empty and current_count >= 10:
        print(f"Milvus {COLLECTION} 已就绪，当前已加载 {current_count} 条图书向量。", flush=True)
        return 0

    books = fetch_mysql_books()
    if not books:
        raise RuntimeError("MySQL ebook_backend.books 中没有图书数据")

    for start in range(0, len(books), BATCH_SIZE):
        batch = books[start : start + BATCH_SIZE]
        texts = [
            f"书名：{b['title']}；作者：{b['author']}；分类：{b['category']}；简介：{b['description']}"
            for b in batch
        ]
        vectors = embed_texts(args.embedding_url, texts)
        records = [
            {
                "book_id": int(b["book_id"]),
                "title": str(b["title"])[:200],
                "category": str(b["category"])[:100],
                "price": int(b["price"]),
                "embedding": vec,
            }
            for b, vec in zip(batch, vectors)
        ]
        milvus_call(
            args.milvus_url,
            "/v2/vectordb/entities/upsert",
            {"collectionName": COLLECTION, "data": records},
        )

    milvus_call(args.milvus_url, "/v2/vectordb/collections/flush", {"collectionName": COLLECTION})
    milvus_call(args.milvus_url, "/v2/vectordb/collections/load", {"collectionName": COLLECTION})
    wait_collection_loaded(args.milvus_url)
    final_count = count_entities(args.milvus_url)
    print(f"Milvus {COLLECTION} 向量入库完成：写入 {len(books)} 本，集合当前记录数 {final_count}。", flush=True)
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as exc:
        print(f"Milvus 向量初始化失败: {exc}", file=sys.stderr)
        sys.exit(1)
