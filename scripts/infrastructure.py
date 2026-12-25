#!/usr/bin/env python3
"""管理 EBook 的本机 MySQL、Kafka、Redis 和 MongoDB，保留容器数据并应用增量表结构。"""
from pathlib import Path
import argparse
import subprocess
import shutil
import sys
import time

ROOT = Path(__file__).resolve().parents[1]
MYSQL = "ebook-mysql-integrated"


def docker_ready():
    """检查 Docker 后台是否可连接，供启动预检和停止操作使用。"""
    if not shutil.which("docker"):
        return False
    try:
        result = subprocess.run(["docker", "info"], capture_output=True, timeout=10)
        return result.returncode == 0
    except subprocess.TimeoutExpired:
        return False


def require_docker():
    """启动前确认容器运行环境可用，避免先关闭现有应用再发现依赖未就绪。"""
    if not docker_ready():
        raise RuntimeError("无法连接 Docker 后台。请打开 Docker Desktop，等待引擎就绪后重试。")


def run(arguments, **options):
    """运行一条中间件命令，非零退出码由入口统一报告。"""
    return subprocess.run(arguments, check=True, text=True, **options)


def mysql(sql):
    """通过标准输入将 SQL 送入项目的 MySQL 容器，返回无表头的查询结果。"""
    return run(["docker", "exec", "-i", MYSQL, "mysql", "-uroot", "-proot",
                "--default-character-set=utf8mb4", "-N", "-s"], input=sql, capture_output=True).stdout


def start():
    """先初始化空业务库，再创建订单库和消息状态表，最后等待中间件健康检查。"""
    require_docker()
    exists = subprocess.run(["docker", "inspect", MYSQL], capture_output=True).returncode == 0
    if not exists:
        run(["docker", "run", "-d", "--name", MYSQL, "-e", "MYSQL_ROOT_PASSWORD=root",
             "-e", "MYSQL_DATABASE=ebook_backend", "-p", "127.0.0.1:3307:3306",
             "-v", "ebook-mysql-integrated-data:/var/lib/mysql", "mysql:8.0"])
    else:
        run(["docker", "start", MYSQL], stdout=subprocess.DEVNULL)
    for attempt in range(90):
        ready = subprocess.run(["docker", "exec", MYSQL, "mysqladmin", "ping", "-uroot", "-proot", "--silent"],
                               capture_output=True).returncode == 0
        if ready:
            break
        time.sleep(1)
    else:
        raise RuntimeError("MySQL 未能就绪")
    count = mysql("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='ebook_backend'").strip()
    if count == "0":
        for name in ["schema.sql", "data.sql"]:
            mysql("USE ebook_backend;\n" + (ROOT / "ebook-backend/src/main/resources" / name).read_text())
    mysql((ROOT / "infrastructure/sql/business.sql").read_text())
    index_count = mysql("SELECT COUNT(*) FROM information_schema.statistics "
                        "WHERE table_schema='ebook_backend' AND table_name='books' "
                        "AND index_name='idx_books_category_price'").strip()
    if index_count == "0":
        mysql("ALTER TABLE ebook_backend.books ADD INDEX idx_books_category_price(category,price)")
    run(["docker", "compose", "-f", str(ROOT / "infrastructure/compose.yaml"), "up", "-d", "--wait", "--wait-timeout", "180"])
    cypher_init = (ROOT / "infrastructure/neo4j/init.cypher").read_text(encoding="utf-8")
    run(["docker", "exec", "-i", "ebook-neo4j-integrated", "cypher-shell",
         "-u", "neo4j", "-p", "ebook123456"], input=cypher_init, capture_output=True)
    print("中间件已就绪：MySQL 3307，Kafka 9092，Redis 6379，MongoDB 27017，Neo4j 7474/7687，Milvus 19530，Attu 3000。", flush=True)


def stop():
    """停止本项目的中间件；保留业务库、订单库、缓存、图谱和向量持久化数据。"""
    if not docker_ready():
        print("Docker 后台不可连接，已跳过容器停止；容器状态暂时无法确认，数据未删除。", flush=True)
        return
    run(["docker", "compose", "-f", str(ROOT / "infrastructure/compose.yaml"), "stop"])
    run(["docker", "stop", MYSQL], stdout=subprocess.DEVNULL)
    print("MySQL、Kafka、Redis、MongoDB、Neo4j、Milvus、Attu 已停止，数据保留。", flush=True)


def main():
    """按 start、stop 或 status 调用对应操作，在查询状态前检查 Docker 是否可达。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["start", "stop", "status"])
    action = parser.parse_args().action
    if action == "start":
        start()
    elif action == "stop":
        stop()
    else:
        if docker_ready():
            run(["docker", "ps", "-a", "--filter", "name=ebook-", "--format", "{{.Names}} {{.Status}} {{.Ports}}"])
        else:
            print("Docker 后台不可连接，容器状态暂时无法确认。")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, subprocess.SubprocessError) as error:
        message = str(error) if isinstance(error, RuntimeError) else "中间件操作失败，请检查 Docker 状态和上方错误信息。"
        print(message, file=sys.stderr)
        sys.exit(1)
