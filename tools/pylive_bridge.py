#!/usr/bin/env python3
"""
PyLive Bridge v5 - local TikTok LIVE connector for the PyLive Fabric mod.

TikTok only accepts *signed* WebSocket connections, which the Java mod cannot produce on its own.
This script uses the maintained `TikTokLive` Python library (it handles signing) and republishes the
events on http://127.0.0.1:<port>/events (Server-Sent Events). In the mod just press Connect.

Usage:
    pip install -U TikTokLive
    python pylive_bridge.py pyrooblastt
    python pylive_bridge.py pyrooblastt --port 8765 --session-id <tiktok sessionid cookie>
    python pylive_bridge.py --demo            # fake events, to test the mod without a live

Optional: set SIGN_API_KEY (or --sign-api-key) with a free Euler Stream key for higher sign limits.
"""
import argparse
import asyncio
import json
import os
import sys
import time

BRIDGE_VERSION = 5


def log(msg):
    print(time.strftime("[%H:%M:%S] ") + str(msg), flush=True)


# --------------------------------------------------------------------------------------------
# tiny SSE hub (stdlib only)
# --------------------------------------------------------------------------------------------
class Hub:
    def __init__(self):
        self.subscribers = set()
        self.last_status = None
        self.last_system = None

    def publish(self, obj):
        if obj.get("type") == "status":
            self.last_status = obj
            if obj.get("connected"):
                self.last_system = None
        elif obj.get("type") == "system":
            self.last_system = obj
        for q in list(self.subscribers):
            try:
                q.put_nowait(obj)
            except asyncio.QueueFull:
                try:
                    q.get_nowait()
                    q.put_nowait(obj)
                except Exception:
                    pass


HUB = Hub()
TARGET_USERNAME = ""
ACTIVE_SERVER = None


async def handle_http(reader, writer):
    try:
        request_line = await asyncio.wait_for(reader.readline(), 10)
        if not request_line:
            return
        headers = {}
        while True:
            line = await asyncio.wait_for(reader.readline(), 10)
            if line in (b"\r\n", b"\n", b""):
                break
            decoded = line.decode("latin-1", errors="replace").strip()
            if ":" in decoded:
                k, v = decoded.split(":", 1)
                headers[k.strip().lower()] = v.strip()

        # Block cross-origin browser requests to localhost bridge
        origin = headers.get("origin", "")
        if origin and not (origin.startswith("http://127.0.0.1") or origin.startswith("http://localhost")):
            writer.write(b"HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
            await writer.drain()
            return

        parts = request_line.decode("latin-1", errors="replace").split()
        path = parts[1] if len(parts) > 1 else "/"

        if path.startswith("/events"):
            writer.write(
                b"HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n"
                b"Cache-Control: no-cache\r\nConnection: keep-alive\r\n\r\n"
            )
            q = asyncio.Queue(maxsize=2000)
            HUB.subscribers.add(q)
            try:
                hello = {"type": "hello", "bridge_version": BRIDGE_VERSION, "username": TARGET_USERNAME}
                writer.write(("data: " + json.dumps(hello) + "\n\n").encode("utf-8"))
                if HUB.last_status:
                    writer.write(("data: " + json.dumps(HUB.last_status, ensure_ascii=False) + "\n\n").encode("utf-8"))
                # replay the last problem (e.g. UserOfflineError) so a late-attaching mod can show it
                if HUB.last_system and not (HUB.last_status or {}).get("connected"):
                    writer.write(("data: " + json.dumps(HUB.last_system, ensure_ascii=False) + "\n\n").encode("utf-8"))
                await writer.drain()
                while True:
                    try:
                        obj = await asyncio.wait_for(q.get(), 10)
                        writer.write(("data: " + json.dumps(obj, ensure_ascii=False) + "\n\n").encode("utf-8"))
                    except asyncio.TimeoutError:
                        writer.write(b": ping\n\n")
                    await writer.drain()
            finally:
                HUB.subscribers.discard(q)
        elif path.startswith("/shutdown"):
            expected_tok = os.environ.get("PYLIVE_BRIDGE_TOKEN", "").strip()
            req_tok = headers.get("x-pylive-token", "").strip()
            if expected_tok and req_tok != expected_tok:
                body = b'{"ok":false,"error":"unauthorized"}'
                writer.write(
                    b"HTTP/1.1 403 Forbidden\r\nContent-Type: application/json\r\nContent-Length: "
                    + str(len(body)).encode() + b"\r\nConnection: close\r\n\r\n" + body
                )
                await writer.drain()
                return
            body = b'{"ok":true,"stopping":true}'
            writer.write(
                b"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                + str(len(body)).encode() + b"\r\nConnection: close\r\n\r\n" + body
            )
            await writer.drain()
            log("shutdown requested by PyLive mod")
            if ACTIVE_SERVER is not None:
                try:
                    ACTIVE_SERVER.close()
                except Exception:
                    pass
            asyncio.get_running_loop().call_later(0.15, lambda: os._exit(0))
        else:
            body = json.dumps({
                "ok": True,
                "bridge_version": BRIDGE_VERSION,
                "username": TARGET_USERNAME,
                "status": HUB.last_status,
            }).encode("utf-8")
            writer.write(
                b"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                + str(len(body)).encode() + b"\r\nConnection: close\r\n\r\n" + body
            )
            await writer.drain()
    except (asyncio.TimeoutError, ConnectionError, asyncio.CancelledError):
        pass
    except Exception as ex:
        log("http error: %r" % (ex,))
    finally:
        try:
            writer.close()
            await asyncio.wait_for(writer.wait_closed(), 1.0)
        except Exception:
            pass


# --------------------------------------------------------------------------------------------
# defensive extractors compatible across TikTokLive v5 / v6 / v7+
# --------------------------------------------------------------------------------------------
def first(*values, default=""):
    for v in values:
        if v not in (None, "", 0):
            return v
    return default


def safe_int(v, default=0):
    try:
        return int(v)
    except Exception:
        return default


def extract_avatar_url(user):
    if user is None:
        return ""
    for attr_name in ("avatar_thumb", "avatar_medium", "avatar_large", "profile_picture", "avatar"):
        img = getattr(user, attr_name, None)
        if img is None:
            continue
        if isinstance(img, str) and img.startswith("http"):
            return img
        for list_attr in ("urls", "url_list", "m_urls"):
            urls = getattr(img, list_attr, None)
            if isinstance(urls, (list, tuple)):
                for u in urls:
                    if isinstance(u, str) and u.startswith("http"):
                        return u
        if isinstance(img, dict):
            for k in ("urls", "url_list", "url"):
                v = img.get(k)
                if isinstance(v, str) and v.startswith("http"):
                    return v
                if isinstance(v, (list, tuple)):
                    for u in v:
                        if isinstance(u, str) and u.startswith("http"):
                            return u
        single = getattr(img, "url", None)
        if isinstance(single, str) and single.startswith("http"):
            return single
    return ""


def user_fields(user):
    if user is None:
        return {"username": "viewer", "nickname": "Viewer", "follower": False, "subscriber": False, "moderator": False, "avatar_url": ""}
    try:
        uid = first(
            getattr(user, "unique_id", None),
            getattr(user, "display_id", None),
            getattr(user, "username", None),
            getattr(user, "id", None),
            default="viewer",
        )
        nick = first(getattr(user, "nickname", None), getattr(user, "nick_name", None), uid, default="Viewer")

        follow = getattr(user, "follow_info", None)
        status = getattr(follow, "follow_status", 0) if follow is not None else getattr(user, "follow_role", 0)
        attr = getattr(user, "user_attr", None)
        moderator = bool(
            (attr is not None and (getattr(attr, "is_admin", False) or getattr(attr, "is_moderator", False)))
            or getattr(user, "is_moderator", False)
        )
        fans_club = getattr(user, "fans_club", None)
        subscriber = bool(
            (fans_club is not None and getattr(fans_club, "data", None))
            or getattr(user, "is_subscriber", False)
        )
        return {
            "username": str(uid).lstrip("@"),
            "nickname": str(nick),
            "follower": bool(safe_int(status, 0) >= 1),
            "subscriber": subscriber,
            "moderator": moderator,
            "avatar_url": extract_avatar_url(user),
        }
    except Exception:
        return {"username": "viewer", "nickname": "Viewer", "follower": False, "subscriber": False, "moderator": False, "avatar_url": ""}


def event_user(event):
    try:
        u = first(
            getattr(event, "user", None),
            getattr(event, "user_info", None),
            getattr(event, "sender", None),
            default=None,
        )
        return user_fields(u)
    except Exception:
        return user_fields(None)


async def safe_close_client(client):
    try:
        if getattr(client, "connected", False):
            await asyncio.wait_for(client.disconnect(), 3.0)
    except Exception:
        pass
    try:
        web = getattr(client, "web", None)
        if web is not None and hasattr(web, "close"):
            res = web.close()
            if asyncio.iscoroutine(res):
                await asyncio.wait_for(res, 2.0)
    except Exception:
        pass


# --------------------------------------------------------------------------------------------
# TikTok connection
# --------------------------------------------------------------------------------------------
async def run_tiktok(args):
    try:
        from TikTokLive import TikTokLiveClient
        from TikTokLive import events as ev
    except ImportError:
        log("TikTokLive is not installed. Run:  pip install -U TikTokLive")
        HUB.publish({"type": "system", "message": "Bridge: TikTokLive is not installed"})
        HUB.publish({"type": "status", "connected": False, "connecting": False, "username": TARGET_USERNAME})
        await asyncio.sleep(0.4)
        os._exit(2)

    if args.sign_api_key:
        os.environ["SIGN_API_KEY"] = args.sign_api_key
        try:
            from TikTokLive.client.web.web_settings import WebDefaults
            WebDefaults.tiktok_sign_api_key = args.sign_api_key
        except Exception:
            pass

    unique_id = args.username.strip().lstrip("@")
    delay = 5
    seen_social = set()

    while True:
        # Always reset status before starting a new connection attempt so late-attaching clients
        # never receive a stale connected=True from an earlier dropped session.
        HUB.publish({"type": "status", "connected": False, "connecting": True, "username": unique_id})

        client = TikTokLiveClient(unique_id="@" + unique_id)
        if args.session_id:
            try:
                client.web.set_session(args.session_id, args.tt_target_idc or None)
            except Exception as ex:
                log("could not set session id: %r" % (ex,))

        @client.on(ev.ConnectEvent)
        async def _on_connect(event):
            try:
                room_id = first(getattr(event, "room_id", None), getattr(client, "room_id", None), default="")
                title = ""
                host_avatar = ""
                try:
                    info = getattr(client, "room_info", None) or {}
                    if isinstance(info, dict):
                        title = info.get("title", "")
                        owner = info.get("owner") or {}
                        if isinstance(owner, dict):
                            for ak in ("avatar_large", "avatar_medium", "avatar_thumb"):
                                av = owner.get(ak)
                                if isinstance(av, dict):
                                    uls = av.get("url_list") or av.get("urls") or []
                                    if uls and isinstance(uls[0], str) and uls[0].startswith("http"):
                                        host_avatar = uls[0]
                                        break
                except Exception:
                    pass
                log("CONNECTED to @%s (room %s)" % (unique_id, room_id))
                HUB.publish({
                    "type": "status",
                    "connected": True,
                    "connecting": False,
                    "username": unique_id,
                    "room_id": str(room_id),
                    "title": str(title or "Live @" + unique_id),
                    "avatar_url": host_avatar,
                })
            except Exception as ex:
                log("connect handler error: %r" % (ex,))

        @client.on(ev.DisconnectEvent)
        async def _on_disconnect(event):
            log("DISCONNECTED from @%s" % unique_id)
            HUB.publish({"type": "status", "connected": False, "connecting": False, "username": unique_id})

        if hasattr(ev, "LiveEndEvent"):
            @client.on(ev.LiveEndEvent)
            async def _on_end(event):
                log("LIVE ENDED")
                HUB.publish({"type": "ended"})
                HUB.publish({"type": "status", "connected": False, "connecting": False, "username": unique_id})

        if hasattr(ev, "EmoteChatEvent"):
            @client.on(ev.EmoteChatEvent)
            async def _on_emote(event):
                try:
                    u = event_user(event)
                    sticker_url = ""
                    emotes = getattr(event, "emotes", None) or getattr(event, "emote_list", None) or []
                    if emotes:
                        em = emotes[0]
                        img = getattr(em, "image", None) or getattr(getattr(em, "emote", None), "image", None)
                        urls = getattr(img, "url_list", None) or getattr(img, "urls", None) or []
                        if urls:
                            sticker_url = str(urls[0])
                    HUB.publish({"type": "chat", **u, "message": "[Sticker]", "sticker_url": sticker_url})
                except Exception as ex:
                    log("emote handler error: %r" % (ex,))

        @client.on(ev.CommentEvent)
        async def _on_comment(event):
            try:
                u = event_user(event)
                text = first(getattr(event, "comment", None), getattr(event, "content", None), default="")
                text = str(text).strip()
                if text:
                    if not args.quiet:
                        log("[CHAT] @%s: %s" % (u["username"], text))
                    HUB.publish({"type": "chat", "message": text, **u})
            except Exception as ex:
                log("comment handler error: %r" % (ex,))

        @client.on(ev.GiftEvent)
        async def _on_gift(event):
            try:
                u = event_user(event)
                gift = first(getattr(event, "gift", None), getattr(event, "m_gift", None), default=None)
                gift_info = getattr(gift, "info", None) if gift is not None else None
                gid = first(
                    getattr(event, "gift_id", None),
                    getattr(gift, "id", None) if gift is not None else None,
                    getattr(gift_info, "id", None) if gift_info is not None else None,
                    default=0,
                )
                name = first(
                    getattr(gift, "name", None) if gift is not None else None,
                    getattr(gift_info, "name", None) if gift_info is not None else None,
                    getattr(event, "gift_name", None),
                    default="",
                )
                coins = safe_int(first(
                    getattr(gift, "diamond_count", None) if gift is not None else None,
                    getattr(gift_info, "diamond_count", None) if gift_info is not None else None,
                    default=1,
                ), 1)
                count = max(1, safe_int(first(
                    getattr(event, "repeat_count", None),
                    getattr(event, "combo_count", None),
                    getattr(gift, "count", None) if gift is not None else None,
                    default=1,
                ), 1))
                group = first(getattr(event, "group_id", None), default="")
                if not args.quiet:
                    log("[GIFT] @%s -> %s (id:%s) x%d" % (u["username"], name or gid, gid, count))
                HUB.publish({
                    "type": "gift",
                    "gift_id": str(gid),
                    "gift_name": str(name),
                    "count": count,
                    "coins": max(1, coins),
                    "group": str(group) or "%s:%s" % (u["username"], gid),
                    **u,
                })
            except Exception as ex:
                log("gift handler error: %r" % (ex,))

        def _emit_social(kind, event):
            try:
                u = event_user(event)
                dedup_key = (kind, u["username"], int(time.time() // 2))
                if dedup_key in seen_social:
                    return
                seen_social.add(dedup_key)
                if len(seen_social) > 500:
                    seen_social.clear()
                if not args.quiet:
                    log("[%s] @%s" % (kind.upper(), u["username"]))
                HUB.publish({"type": kind, **u})
            except Exception as ex:
                log("social handler error: %r" % (ex,))

        if hasattr(ev, "FollowEvent"):
            @client.on(ev.FollowEvent)
            async def _on_follow(event):
                _emit_social("follow", event)

        if hasattr(ev, "ShareEvent"):
            @client.on(ev.ShareEvent)
            async def _on_share(event):
                _emit_social("share", event)

        # Fallback for TikTokLive versions that emit Follow/Share via SocialEvent
        if hasattr(ev, "SocialEvent"):
            @client.on(ev.SocialEvent)
            async def _on_social(event):
                try:
                    action = safe_int(getattr(event, "action", 0), 0)
                    hint = str(first(
                        getattr(event, "display_type", None),
                        getattr(event, "label", None),
                        default="",
                    )).lower()
                    if action == 1 or "follow" in hint:
                        _emit_social("follow", event)
                    elif action == 3 or "share" in hint:
                        _emit_social("share", event)
                except Exception as ex:
                    log("social fallback error: %r" % (ex,))

        if hasattr(ev, "JoinEvent"):
            @client.on(ev.JoinEvent)
            async def _on_join(event):
                try:
                    HUB.publish({"type": "join", **event_user(event)})
                except Exception:
                    pass

        if hasattr(ev, "LikeEvent"):
            @client.on(ev.LikeEvent)
            async def _on_like(event):
                try:
                    u = event_user(event)
                    cnt = max(1, safe_int(first(
                        getattr(event, "count", None),
                        getattr(event, "likes", None),
                        getattr(event, "like_count", None),
                        default=1,
                    ), 1))
                    tot = safe_int(first(
                        getattr(event, "total", None),
                        getattr(event, "total_likes", None),
                        default=0,
                    ), 0)
                    if not args.quiet:
                        log("[LIKE] @%s +%d (total %d)" % (u["username"], cnt, tot))
                    HUB.publish({"type": "like", "count": cnt, "total": tot, **u})
                except Exception as ex:
                    log("like handler error: %r" % (ex,))

        if hasattr(ev, "RoomUserSeqEvent"):
            @client.on(ev.RoomUserSeqEvent)
            async def _on_viewers(event):
                try:
                    total = safe_int(first(
                        getattr(event, "total", None),
                        getattr(event, "total_user", None),
                        getattr(event, "m_total", None),
                        default=0,
                    ), 0)
                    if total > 0:
                        HUB.publish({"type": "viewers", "count": total})
                except Exception:
                    pass

        try:
            log("connecting to @%s ..." % unique_id)
            HUB.publish({"type": "system", "message": "Bridge connecting to @" + unique_id + "..."})
            await client.connect()
            delay = 5
        except asyncio.CancelledError:
            raise
        except Exception as ex:
            name = type(ex).__name__
            msg = "%s: %s" % (name, str(ex).splitlines()[0] if str(ex) else "")
            log("connect failed -> " + msg)
            HUB.publish({"type": "system", "message": "Bridge: " + msg[:180]})
            if name == "UserNotFoundError":
                log("username not found; check the spelling")
        finally:
            # Always mark disconnected and clean up HTTP/WS resources so HUB.last_status is never stale.
            HUB.publish({"type": "status", "connected": False, "connecting": False, "username": unique_id})
            await safe_close_client(client)

        log("retrying in %ds (Ctrl+C to quit)" % delay)
        await asyncio.sleep(delay)
        delay = min(delay * 2, 20)


async def run_demo():
    HUB.publish({"type": "status", "connected": True, "connecting": False, "username": "demo", "room_id": "0", "title": "PyLive demo stream"})
    users = [("pyrooblastt", "Pyrooblastt"), ("budi", "Budi"), ("sari", "Sari"), ("andi", "Andi")]
    i = 0
    while True:
        await asyncio.sleep(2.5)
        i += 1
        uname, nick = users[i % len(users)]
        base = {"username": uname, "nickname": nick, "follower": i % 2 == 0, "subscriber": False, "moderator": i % 4 == 0}
        kind = i % 7
        if kind == 0:
            HUB.publish({"type": "chat", "message": "halo dari demo %d ini pesan cukup panjang buat test word wrap" % i, **base})
        elif kind == 1:
            HUB.publish({"type": "chat", "message": "!pyreq lofi hip hop", **base})
        elif kind == 2:
            HUB.publish({"type": "follow", **base})
        elif kind == 3:
            HUB.publish({"type": "gift", "gift_id": "7934", "gift_name": "Heart Me", "count": 1, "coins": 1,
                         "group": uname + ":7934", **base})
        elif kind == 4:
            HUB.publish({"type": "like", "count": 10, "total": i * 10, **base})
        elif kind == 5:
            HUB.publish({"type": "share", **base})
        else:
            HUB.publish({"type": "viewers", "count": 15 + i})


async def main():
    ap = argparse.ArgumentParser(description="PyLive TikTok bridge")
    ap.add_argument("username", nargs="?", help="TikTok @username that is LIVE")
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--session-id", default=os.environ.get("TIKTOK_SESSION_ID", ""))
    ap.add_argument("--tt-target-idc", default=os.environ.get("TIKTOK_TARGET_IDC", ""))
    ap.add_argument("--sign-api-key", default=os.environ.get("SIGN_API_KEY", ""))
    ap.add_argument("--quiet", action="store_true", help="suppress per-event terminal logs")
    ap.add_argument("--demo", action="store_true", help="emit fake events instead of connecting to TikTok")
    args = ap.parse_args()
    if not args.demo and not args.username:
        ap.error("username is required (or use --demo)")
    global TARGET_USERNAME, ACTIVE_SERVER
    TARGET_USERNAME = "demo" if args.demo else args.username.strip().lstrip("@").lower()

    server = await asyncio.start_server(handle_http, args.host, args.port, reuse_address=True)
    ACTIVE_SERVER = server
    log("PyLive bridge v%d listening on http://%s:%d/events -> press Connect in PyLive" % (BRIDGE_VERSION, args.host, args.port))
    worker = asyncio.create_task(run_demo() if args.demo else run_tiktok(args))
    async with server:
        await worker


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        pass
    except OSError as ex:
        print("Cannot start bridge: %s (is another bridge already running on this port?)" % ex)
        sys.exit(1)
