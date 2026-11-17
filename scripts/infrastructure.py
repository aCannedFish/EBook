#!/usr/bin/env python3
"""管理 EBook 的本机 MySQL、Kafka 和 Redis，保留容器数据并应用增量表结构。"""
from pathlib import Path
import argparse
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
MYSQL = "ebook-mysql-integrated"


def run(arguments, **options):
    return subprocess.run(arguments, check=True, text=True, **options)


def mysql(sql):
    return run(["docker", "exec", "-i", MYSQL, "mysql", "-uroot", "-proot",
                "--default-character-set=utf8mb4", "-N", "-s"], input=sql, capture_output=True).stdout


def start():
    """先初始化空业务库，再创建订单库和消息状态表，最后等待中间件健康检查。"""
    run(["docker", "info"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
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
    run(["docker", "compose", "-f", str(ROOT / "infrastructure/compose.yaml"), "up", "-d", "--wait", "--wait-timeout", "120"])
    print("中间件已就绪：MySQL 3307，Kafka 9092，Redis 6379。", flush=True)


def stop():
    """停止本项目的中间件；保留业务库、订单库和缓存持久化数据。"""
    run(["docker", "compose", "-f", str(ROOT / "infrastructure/compose.yaml"), "stop"])
    run(["docker", "stop", MYSQL], stdout=subprocess.DEVNULL)
    print("MySQL、Kafka、Redis 已停止，数据保留。", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["start", "stop", "status"])
    action = parser.parse_args().action
    if action == "start":
        start()
    elif action == "stop":
        stop()
    else:
        run(["docker", "ps", "-a", "--filter", "name=ebook-", "--format", "{{.Names}} {{.Status}} {{.Ports}}"])


if __name__ == "__main__":
    main()
