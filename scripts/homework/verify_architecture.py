#!/usr/bin/env python3
"""通过真实 HTTP、Kafka、Redis 和 MySQL 验证作业5至8，保存不含凭证的原始响应。"""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path
import csv
import json
import subprocess
import time
import urllib.error
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
DOCS = ROOT / "docs/assignments"
BASE = "http://127.0.0.1:8080"


def request(method, path, body=None, token=None):
    """记录实际请求方法、状态、响应体和耗时，Authorization 只记录是否存在。"""
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    call = urllib.request.Request(BASE + path, method=method, headers=headers,
                                  data=None if body is None else json.dumps(body).encode())
    started = time.monotonic()
    try:
        response = urllib.request.urlopen(call, timeout=90)
    except urllib.error.HTTPError as error:
        response = error
    raw = response.read().decode()
    return {
        "method": method, "path": path, "authorizationPresent": bool(token),
        "status": response.status, "elapsedMs": round((time.monotonic() - started) * 1000, 2),
        "headers": dict(response.headers), "body": json.loads(raw) if raw else None,
        "capturedAt": datetime.now(timezone.utc).isoformat(),
    }


def login(username, password):
    """使用课程账号登录并提取 accessToken，后续请求以该身份访问受保护接口。"""
    result = request("POST", "/api/v1/users/login", {"username": username, "password": password})
    assert result["status"] == 200
    return result["body"]["accessToken"]


def save(number, name, value):
    """将本次验证的结构化结果写到对应 hw 目录，供截图核对和报告生成使用。"""
    target = DOCS / f"hw{number}" / name
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(value, ensure_ascii=False, indent=2))


def mysql(sql):
    """仅用于重复投递验证时读取本轮消息，不输出数据库凭证或整库内容。"""
    result = subprocess.run(["docker", "exec", "-i", "ebook-mysql-integrated", "mysql", "-uroot", "-proot",
                             "--default-character-set=utf8mb4", "-N", "-s"], input=sql,
                            text=True, capture_output=True, check=True)
    return result.stdout.strip()


def stream(id, token):
    """逐帧保存 SSE 事件并读到 HTTP 流结束，使缺失结束块的响应也能触发测试失败。"""
    call = urllib.request.Request(BASE + f"/api/orders/{id}/stream",
                                  headers={"Authorization": "Bearer " + token, "Accept": "text/event-stream"})
    started = time.monotonic()
    frames, lines, raw = [], [], []
    with urllib.request.urlopen(call, timeout=30) as response:
        content_type = response.headers["Content-Type"]
        for encoded in response:
            line = encoded.decode("utf-8")
            raw.append(line)
            if line.strip():
                lines.append(line.rstrip("\r\n"))
                continue
            # SSE 的空行界定一个事件，将多行 data 合并后再解析 JSON。
            data = "\n".join(line[5:].lstrip() for line in lines if line.startswith("data:"))
            name = next((line[6:].strip() for line in lines if line.startswith("event:")), "message")
            lines = []
            if data:
                event = json.loads(data)
                frames.append({"event": name, "elapsedMs": round((time.monotonic() - started) * 1000, 2), "data": event})
    return {"method": "GET", "path": f"/api/orders/{id}/stream", "status": 200,
            "contentType": content_type, "events": frames, "raw": "".join(raw)}


def order_case(token, book_id, fail):
    """以相同图书和数量运行成功或故障用例，核对 202、推送终态、库存差额与订单数。"""
    accepted = request("POST", "/api/orders", {"items": [{"bookId": book_id, "qty": 1}], "simulateFailure": fail}, token)
    assert accepted["status"] == 202, accepted
    assert accepted["elapsedMs"] < 1500, "提交请求等待了消费处理"
    id = accepted["body"]["id"]
    pushed = stream(id, token)
    expected = "FAILED" if fail else "SUCCEEDED"
    assert pushed["contentType"].startswith("text/event-stream")
    assert pushed["events"][-1]["event"] == "result"
    assert pushed["events"][-1]["data"]["status"] == expected
    assert pushed["events"][-1]["elapsedMs"] > 500
    proof = request("GET", f"/api/admin/architecture/orders/{id}", token=token)
    inventory = proof["body"]["inventory"]
    assert inventory["status"] == ("RELEASED" if fail else "CONFIRMED")
    item = inventory["items"][0]
    assert item["stockAfter"] == item["stockBefore"] - (0 if fail else 1)
    assert len(proof["body"]["orders"]) == (0 if fail else 1)
    return {"accepted": accepted, "stream": pushed, "proof": proof}


def verify_invalidation(admin, book_id):
    """先读取有效缓存，再修改数据库库存，确认下一次读取查库获得新值。"""
    time.sleep(1.1)
    original = request("GET", f"/api/v1/books/{book_id}", token=admin)
    quantity = original["body"]["stockQty"]
    try:
        changed = request("PATCH", f"/api/v1/books/{book_id}/stock", {"stockQty": quantity + 1}, admin)
        fresh = request("GET", f"/api/v1/books/{book_id}", token=admin)
        assert changed["status"] == fresh["status"] == 200
        assert fresh["body"]["stockQty"] == quantity + 1
        assert fresh["headers"].get("X-Book-Cache") == "MISS"
        save(7, "invalidation.json", {"before": original, "write": changed, "after": fresh})
    finally:
        request("PATCH", f"/api/v1/books/{book_id}/stock", {"stockQty": quantity}, admin)


def main():
    """准备专用书目，顺序验证正常下单、补偿、缓存失效、并发流控和十万条数据的执行计划。"""
    admin = login("admin", "admin123")
    reader = login("DefaultUser", "123456")
    fixture_isbn = "9900000000005"
    found = request("GET", f"/api/v1/books?isbn={fixture_isbn}", token=admin)["body"]["items"]
    if found:
        book = found[0]
    else:
        created = request("POST", "/api/v1/books", {
            "title": "架构课程验证图书", "author": "课程模拟作者", "price": 80,
            "category": "计算机", "publisher": "课程模拟出版社", "isbn": fixture_isbn,
            "format": "纸质书", "stockQty": 20, "description": "用于排队下单、跨库补偿与缓存验证。",
        }, admin)
        assert created["status"] == 201, created
        book = created["body"]
    book_id = book["id"]
    request("PATCH", f"/api/v1/books/{book_id}/stock", {"stockQty": 20}, admin)
    normal = order_case(admin, book_id, False)
    failed = order_case(admin, book_id, True)
    save(5, "flow.json", normal)
    save(6, "transactions.json", {"normal": normal, "exception": failed})

    # 同一 Kafka 消息再次投递时，终态任务不重复扣减库存，也不生成第二张订单。
    id = normal["accepted"]["body"]["id"]
    command = mysql(f"SELECT command_json FROM ebook_backend.order_jobs WHERE id='{id}'")
    subprocess.run(["docker", "exec", "-i", "ebook-kafka-integrated", "/opt/kafka/bin/kafka-console-producer.sh",
                    "--bootstrap-server", "localhost:9092", "--topic", "order-events"],
                   input=command + "\n", text=True, capture_output=True, check=True)
    time.sleep(.5)
    duplicate = request("GET", f"/api/admin/architecture/orders/{id}", token=admin)["body"]
    assert len(duplicate["orders"]) == 1
    assert duplicate["inventory"]["items"][0]["stockAfter"] == normal["proof"]["body"]["inventory"]["items"][0]["stockAfter"]
    assert request("GET", f"/api/orders/{id}", token=reader)["status"] == 403
    assert request("GET", f"/api/orders/{id}/stream", token=reader)["status"] == 403
    assert request("GET", f"/api/orders/{id}/stream")["status"] == 401
    assert request("POST", "/api/orders", {"items": [{"bookId": book_id, "qty": 1}], "simulateFailure": True}, reader)["status"] == 403
    assert request("GET", "/api/admin/architecture", token=reader)["status"] == 403

    time.sleep(1.1)
    request("DELETE", f"/api/admin/architecture/cache/{book_id}", token=admin)
    request("DELETE", "/api/admin/architecture/cache/999999999", token=admin)
    before = request("GET", "/api/admin/architecture", token=admin)
    cached = [request("GET", f"/api/v1/books/{id}", token=admin) for id in [book_id, book_id, 999999999, 999999999]]
    assert [entry["status"] for entry in cached] == [200, 200, 404, 404]
    assert cached[0]["headers"].get("X-Book-Cache") == "MISS"
    assert cached[1]["headers"].get("X-Book-Cache") == "HIT"
    after = request("GET", "/api/admin/architecture", token=admin)
    assert after["body"]["cache"]["databaseLoads"] - before["body"]["cache"]["databaseLoads"] == 2
    assert after["body"]["cache"]["nullHits"] - before["body"]["cache"]["nullHits"] == 1
    save(7, "cache.json", {"before": before, "requests": cached, "after": after})
    verify_invalidation(admin, book_id)
    time.sleep(1.1)
    with ThreadPoolExecutor(max_workers=40) as pool:
        pressure = list(pool.map(lambda _: request("GET", f"/api/v1/books/{book_id}", token=admin), range(40)))
    counts = {str(status): sum(result["status"] == status for result in pressure) for status in [200, 429]}
    assert int(counts["429"]) > 0 and int(counts["200"]) > 0
    save(7, "pressure.json", {"concurrency": 40, "counts": counts, "responses": pressure})
    with (DOCS / "hw7/pressure.csv").open("w") as output:
        writer = csv.writer(output)
        writer.writerow(["request", "status", "elapsedMs"])
        writer.writerows((index + 1, row["status"], row["elapsedMs"]) for index, row in enumerate(pressure))
    benchmark = request("POST", "/api/admin/architecture/benchmark", token=admin)
    assert benchmark["body"]["bookCount"] == 100000
    explain = benchmark["body"]["explain"][0]
    assert explain["type"] == "range" and explain["key"] == "idx_books_category_price"
    assert "Using index" in explain["Extra"]
    save(8, "explain.json", benchmark)
    save(5, "fixture.json", {"bookId": book_id, "isbn": fixture_isbn})
    print(f"作业5至8真实联调通过：Kafka/SSE、Saga成功与补偿、缓存及空值命中、40并发限流{counts}、10万书目EXPLAIN。")


if __name__ == "__main__":
    main()
