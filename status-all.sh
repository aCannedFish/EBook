#!/usr/bin/env bash
# 显示各应用服务的端口状态和访问地址。
set -euo pipefail
ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
exec python3 "$ROOT_DIR/scripts/services.py" status
