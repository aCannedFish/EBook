#!/usr/bin/env bash
# 只停止本项目订单中心。
set -euo pipefail
ORDER_PROJECT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
exec "$ORDER_PROJECT_DIR/stop-all.sh" --orders
