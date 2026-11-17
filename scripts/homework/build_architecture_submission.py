"""按作业5至8打包自编源文件、模板报告和真实证据，排除依赖与编译产物。"""
from pathlib import Path
from zipfile import ZipFile
import hashlib
import json

from build_submission import collect, write_archive

ROOT = Path(__file__).resolve().parents[2]
OUTPUT = ROOT / "deliverables"
STUDENT = "524031910113"

# 提交源文件及依赖声明；既有书籍封面不重复打包，前端可使用项目已有资源或Logo回退。
SOURCE = [
    "README.md", "package.json", "run-all.sh", "stop-all.sh", "status-all.sh",
    "requirements-docs.txt", "infrastructure", "scripts/services.py", "scripts/infrastructure.py",
    "ebook-backend/src", "ebook-backend/pom.xml", "ebook-backend/run-local.sh", "ebook-backend/stop-local.sh",
    "ebook-orders/src", "ebook-orders/pom.xml", "ebook-orders/README.md",
    "ebook-orders/run-local.sh", "ebook-orders/stop-local.sh",
    "ebook-frontend/src", "ebook-frontend/package.json", "ebook-frontend/package-lock.json",
    "ebook-frontend/index.html", "ebook-frontend/vite.config.js", "ebook-frontend/public/assets/logo.svg",
    "ebook-frontend/run-local.sh", "ebook-frontend/stop-local.sh",
    "ebook-agent/backend", "ebook-agent/data/policy.txt", "ebook-agent/requirements.txt", "ebook-agent/pytest.ini",
    "ebook-agent/.env.example", "ebook-agent/README.md", "ebook-agent/run-local.sh", "ebook-agent/stop-local.sh",
    "scripts/homework/templates/作业模版.docx", "scripts/homework/report_document.py",
    "scripts/homework/build_architecture_reports.py", "scripts/homework/build_architecture_submission.py",
    "scripts/homework/build_submission.py", "scripts/homework/verify_architecture.py",
    "scripts/homework/capture_architecture.cjs", "scripts/homework/verify_checkout.cjs",
]


def validate():
    """核对图片来自本轮浏览器原图，且模板未修改的部件逐字节保留。"""
    capture = json.loads((ROOT / "docs/assignments/architecture-captures.json").read_text())
    hashes = set()
    for entry in capture["screenshots"]:
        value = hashlib.sha256((ROOT / entry["file"]).read_bytes()).hexdigest()
        assert value == entry["sha256"], entry["file"]
        hashes.add(value)
    template = ROOT / "scripts/homework/templates/作业模版.docx"
    with ZipFile(template) as reference:
        for number in range(5, 9):
            with ZipFile(OUTPUT / f"{STUDENT}-作业{number}.docx") as report:
                media = [name for name in report.namelist() if name.startswith("word/media/")]
                assert len(media) == (2 if number == 5 else 1)
                assert all(hashlib.sha256(report.read(name)).hexdigest() in hashes for name in media)
                for name in reference.namelist():
                    if name not in {"word/document.xml", "word/_rels/document.xml.rels", "[Content_Types].xml"}:
                        assert report.read(name) == reference.read(name), name


def main():
    OUTPUT.mkdir(exist_ok=True)
    validate()
    sources = {"source/" + name: file for name, file in collect(SOURCE).items()}
    readme = """# 作业5至8

四次作业集成在同一个EBook中。每个作业包包含对应模板报告、完整自编源文件、脚本、配置及该作业真实证据。

source/保留书城的目录结构，复制到EBook根目录可更新现有项目。包内包含Java、React和Agent的源文件与依赖声明，未包含第三方Jar、node_modules、虚拟环境、编译产物、模型权重和本机.env。书籍封面沿用原项目，缺少封面时页面回退到Logo。

运行需要JDK21、Maven3.8+、Node18+、Python3.10+、Docker Desktop及lsof。在source/执行 ./run-all.sh，停止执行 ./stop-all.sh，状态执行 ./status-all.sh。首次启动会下载依赖及Kafka/Redis镜像，并在原MySQL实例追加订单库和必要表结构。

前端 http://127.0.0.1:5173；书城后端 http://127.0.0.1:8080；订单中心 http://127.0.0.1:8081；Agent http://127.0.0.1:8000。MySQL 3307、Kafka 9092、Redis 6379。演示普通账号DefaultUser/123456，管理员admin/admin123。

购物车结算使用Kafka排队及SSE进度。管理员登录后打开“运行检查”，可验证正常下单、异常补偿、缓存、40并发限流及10万条书目的执行计划。Agent未配置模型密钥时使用离线模式，作业5至8无需调用外部模型。

每个压缩包附MANIFEST.json，记录逐文件SHA-256。截图由真实浏览器直接采集，architecture-captures.json记录原图哈希。报告使用课程作业模板。
"""
    names = []
    for number in range(5, 9):
        filename = f"{STUDENT}-作业{number}.zip"
        names.append(filename)
        files = dict(sources)
        files[f"{STUDENT}-作业{number}.docx"] = OUTPUT / f"{STUDENT}-作业{number}.docx"
        evidence = collect([f"docs/assignments/hw{number}", "docs/assignments/architecture-captures.json"])
        files.update(evidence)
        if number == 8:
            files["schema.sql"] = ROOT / "ebook-backend/src/main/resources/benchmark-schema.sql"
            files["generate-books.sql"] = ROOT / "ebook-backend/src/main/resources/benchmark-data.sql"
        write_archive(OUTPUT / filename, files, {"README.md": f"# 作业{number}\n\n" + readme.split("\n", 1)[1]})
    (OUTPUT / "作业5至8说明.md").write_text(readme)
    write_archive(OUTPUT / f"{STUDENT}-作业5至8.zip", {name: OUTPUT / name for name in names}, {"README.md": readme})


if __name__ == "__main__":
    main()
