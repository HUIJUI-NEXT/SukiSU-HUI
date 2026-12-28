#!/usr/bin/env python3
"""HUI 社区机器人。

只做社区侧的事，不碰设备：公告推送、构建结果播报、常见问题应答、仓库链接。
所有密钥从环境变量读取，仓库里没有 token——公开仓库里的 token 会被爬虫在几分钟内找到。

用法：
    TELEGRAM_BOT_TOKEN=... TG_CHANNEL=@HuiJuiSU TG_GROUP=@Huijuiforge python3 hui_bot.py

命令：
    /start   /help    介绍与命令列表
    /links            频道、群、仓库、发布页
    /build            最近一次构建状态（读取 build-state.json）
    /status           本机可见的版本信息（静态，来自 version.json）
"""

from __future__ import annotations

import json
import logging
import os
import sys
import time
from pathlib import Path
from typing import Any

import urllib.parse
import urllib.request

API = "https://api.telegram.org/bot{token}/{method}"
TOKEN = os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()
CHANNEL = os.environ.get("TG_CHANNEL", "@HuiJuiSU")
GROUP = os.environ.get("TG_GROUP", "@Huijuiforge")
REPO = os.environ.get("HUI_REPO", "https://github.com/huijui123neo/hui-manager")
STATE = Path(os.environ.get("HUI_STATE", "build-state.json"))

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
log = logging.getLogger("hui-bot")


def call(method: str, **params: Any) -> dict[str, Any]:
    """调用 Bot API；失败时返回带 error 的字典而不是抛异常，轮询不该被单次失败打断。"""
    if not TOKEN:
        raise SystemExit("TELEGRAM_BOT_TOKEN 未设置")
    data = urllib.parse.urlencode({k: v for k, v in params.items() if v is not None}).encode()
    request = urllib.request.Request(API.format(token=TOKEN, method=method), data=data)
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return json.loads(response.read().decode("utf-8"))
    except Exception as error:  # noqa: BLE001 - 轮询需要吞掉所有网络错误
        log.warning("call %s failed: %s", method, error)
        return {"ok": False, "error": str(error)}


def links_text() -> str:
    return "\n".join(
        [
            "*HUIJUI root 管理器*",
            "",
            f"频道 / Channel: {CHANNEL}",
            f"群组 / Group: {GROUP}",
            f"源码 / Source: {REPO}",
            f"发布 / Releases: {REPO}/releases",
            "",
            "频道发版本公告，群组用来反馈问题。两边都能问，群里回得更快。",
        ]
    )


def build_text() -> str:
    if not STATE.is_file():
        return "还没有构建记录。\nNo build recorded yet."
    try:
        state = json.loads(STATE.read_text(encoding="utf-8"))
    except Exception:  # noqa: BLE001
        return "构建记录损坏。\nBuild record is unreadable."
    return "\n".join(
        [
            "*最近构建 / Latest build*",
            "",
            f"版本 / Version: {state.get('version', '?')}",
            f"提交 / Commit: {state.get('commit', '?')}",
            f"状态 / Status: {state.get('status', '?')}",
            f"时间 / Time: {state.get('time', '?')}",
            f"产物 / Artifacts: {state.get('artifacts', '?')}",
        ]
    )


HELP = "\n".join(
    [
        "*命令 / Commands*",
        "/links – 频道、群与仓库链接",
        "/build – 最近一次构建状态",
        "/status – 管理器版本说明",
        "/help – 显示这条帮助",
        "",
        "直接提问也可以，群里的回复会更快。",
    ]
)

STATUS = "\n".join(
    [
        "*HUIJUI root 管理器*",
        "",
        "基于 SukiSU 的管理器分支，带主题商店、模块仓库、SuSFS/KPM 配置与内置 HUI Agent。",
        "需要设备已通过 SukiSU 内核获得 root；没有内核时应用仍可打开，但功能受限。",
        "",
        "安装前请确认你的机型和 Android 版本，刷入内核模块之前先备份 boot。",
    ]
)


def handle(update: dict[str, Any]) -> None:
    message = update.get("message") or update.get("edited_message") or {}
    text = (message.get("text") or "").strip()
    chat = message.get("chat") or {}
    chat_id = chat.get("id")
    if not chat_id or not text.startswith("/"):
        return
    command = text.split()[0].split("@")[0].lower()
    reply = {
        "/start": links_text,
        "/help": lambda: HELP,
        "/links": links_text,
        "/build": build_text,
        "/status": lambda: STATUS,
    }.get(command)
    if reply is None:
        return
    body = reply() if callable(reply) else reply
    call("sendMessage", chat_id=chat_id, text=body, parse_mode="Markdown",
         disable_web_page_preview="true")


def announce(text: str) -> None:
    """给频道发一条公告；由 CI 或人工调用。"""
    log.info("announce: %s", text.splitlines()[0] if text else "")
    call("sendMessage", chat_id=CHANNEL, text=text, parse_mode="Markdown",
         disable_web_page_preview="true")


def poll_once(offset: int | None) -> int | None:
    result = call("getUpdates", offset=offset, timeout=25)
    if not result.get("ok"):
        return offset
    for update in result.get("result", []):
        offset = update["update_id"] + 1
        try:
            handle(update)
        except Exception as error:  # noqa: BLE001 - 单条消息失败不影响后续
            log.warning("handle failed: %s", error)
    return offset


def main() -> None:
    if len(sys.argv) > 1 and sys.argv[1] == "announce":
        announce(" ".join(sys.argv[2:]) or "HUI 更新已发布，查看频道置顶。")
        return
    log.info("bot starting, channel=%s group=%s", CHANNEL, GROUP)
    offset: int | None = None
    while True:
        offset = poll_once(offset)
        time.sleep(1)


if __name__ == "__main__":
    main()
