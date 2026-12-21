#!/usr/bin/env bash
# 只有一条内网穿透隧道时的启动脚本（TCP 型隧道，本地端口 47832）
# 用法：./start_single_tunnel.sh 你的令牌 [本地端口=47832]
set -e
cd "$(dirname "$0")"
TOKEN="${1:-}"
PORT="${2:-47832}"
if [ -z "$TOKEN" ]; then
  echo "用法: ./start_single_tunnel.sh <token> [本地端口]"
  echo "例:   ./start_single_tunnel.sh mytoken 47832"
  exit 1
fi
echo "单端口模式：网站 + /api/message + TCP 行协议 + 离线补发，全部走 127.0.0.1:$PORT"
echo "穿透平台请建【1 条 TCP 隧道】指向本机 $PORT"
echo "控制台: http://穿透域名:远程端口/?token=$TOKEN"
echo "App 两处都填: 穿透域名:远程端口"
exec python3 server.py --single-port --token "$TOKEN" --http-port "$PORT"
