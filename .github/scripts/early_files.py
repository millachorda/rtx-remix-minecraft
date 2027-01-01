"""Keeps the newest early build of every Minecraft version in the private early-files forum on Discord.

    early_files.py prepare VERSION...          one post per Minecraft version, made once and never in parallel
    early_files.py put VERSION LOADER FILE     the bot's message for that loader, replaced in place

The logs of a public repository are public: print counts and versions only, never links or ids.
"""
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone

GUILD = "1588315689020825655"
LIMIT = 10 * 1024 * 1024  # Discord's limit for a server without boosts
LOADERS = {"fabric": "Fabric", "forge": "Forge", "neoforge": "NeoForge"}
GUIDE = ("The newest early build for Minecraft {version}, one message per loader. Files are replaced here when something is fixed.\n\n"
         "**First time:** get the ZIP from the newest \"Early build\" post on Patreon and unzip all of it.\n"
         "**To update:** put the file for your loader in the `jars` folder of that ZIP, close Minecraft, open the installer, "
         "tick your version and press Install.\n\n"
         "Back up your worlds first. Found a problem? Tell me in early-feedback.")


def body(data, file=None):
    """The request body and its type: plain JSON, or JSON with one attached file."""
    if file is None:
        return json.dumps(data).encode(), "application/json"
    name, content = file
    mark = "early-files-boundary-7d1f3c"
    head = (f'--{mark}\r\nContent-Disposition: form-data; name="payload_json"\r\nContent-Type: application/json\r\n\r\n{json.dumps(data)}\r\n'
            f'--{mark}\r\nContent-Disposition: form-data; name="files[0]"; filename="{name}"\r\nContent-Type: application/java-archive\r\n\r\n')
    return head.encode() + content + f"\r\n--{mark}--\r\n".encode(), f"multipart/form-data; boundary={mark}"


def caller(token):
    def call(method, path, data=None, file=None):
        raw, kind = (None, None) if data is None else body(data, file)
        for _ in range(8):
            request = urllib.request.Request("https://discord.com/api/v10" + path, raw, {
                "Authorization": f"Bot {token}", "User-Agent": "DiscordBot (https://github.com/millachorda/rtx-remix-minecraft, 1)",
                **({"Content-Type": kind} if kind else {})}, method=method)
            try:
                with urllib.request.urlopen(request, timeout=60) as answer:
                    text = answer.read()
                    return json.loads(text) if text else {}
            except urllib.error.HTTPError as error:
                if error.code == 429 or error.code >= 500:
                    time.sleep(min(float(error.headers.get("Retry-After") or 3), 60))
                    continue
                raise RuntimeError(f"Discord answered {error.code} to a {method}") from None  # the path holds ids
        raise RuntimeError("Discord kept refusing: rate limited")
    return call


def title(version):
    return f"Minecraft {version}"


def posts(call, forum):
    """Every post of the forum by name, the sleeping ones too."""
    found = {t["name"]: t for t in call("GET", f"/guilds/{GUILD}/threads/active")["threads"] if t["parent_id"] == forum}
    before = ""
    while True:
        page = call("GET", f"/channels/{forum}/threads/archived/public?limit=100{before}")
        for thread in page["threads"]:
            found.setdefault(thread["name"], thread)
        if not page.get("has_more"):
            return found
        before = "&before=" + page["threads"][-1]["thread_metadata"]["archive_timestamp"].replace("+", "%2B")


def prepare(call, forum, versions):
    have, made = posts(call, forum), 0
    for version in versions:
        if title(version) not in have:
            call("POST", f"/channels/{forum}/threads", {"name": title(version), "auto_archive_duration": 10080, "message": {
                "content": GUIDE.format(version=version), "allowed_mentions": {"parse": []}}})
            made += 1
    return made


def put(call, forum, version, loader, name, content, now):
    if len(content) > LIMIT:
        raise RuntimeError(f"{version} {loader} is over Discord's 10 MB")
    post = posts(call, forum).get(title(version))
    if post is None:
        raise RuntimeError(f"no post for {version}: run prepare first")
    if post["thread_metadata"]["archived"]:
        call("PATCH", f"/channels/{post['id']}", {"archived": False})
    label = f"**{LOADERS[loader]}**"
    me = call("GET", "/users/@me")["id"]
    old = next((m for m in call("GET", f"/channels/{post['id']}/messages?limit=100")
                if m["author"]["id"] == me and m["content"].startswith(label + " ")), None)
    data = {"content": f"{label} - updated <t:{int(now.timestamp())}:f>", "attachments": [{"id": 0, "filename": name}],
            "allowed_mentions": {"parse": []}}
    if old:
        call("PATCH", f"/channels/{post['id']}/messages/{old['id']}", data, (name, content))
    else:
        call("POST", f"/channels/{post['id']}/messages", data, (name, content))
    return bool(old)


def main(args):
    token, forum = os.environ.get("DISCORD_TOKEN", "").strip(), os.environ.get("EARLY_FORUM", "").strip()
    if not token or not re.fullmatch(r"\d{17,20}", forum):
        raise RuntimeError("DISCORD_TOKEN or EARLY_FORUM is not set")
    call = caller(token)
    if args[:1] == ["prepare"] and len(args) > 1:
        print("posts made:", prepare(call, forum, args[1:]))
    elif args[:1] == ["put"] and len(args) == 4 and args[2] in LOADERS:
        with open(args[3], "rb") as file:
            replaced = put(call, forum, args[1], args[2], os.path.basename(args[3]), file.read(), datetime.now(timezone.utc))
        print(args[1], args[2], "replaced" if replaced else "added")
    else:
        raise RuntimeError("usage: early_files.py prepare VERSION... | put VERSION LOADER FILE")


if __name__ == "__main__":
    try:
        main(sys.argv[1:])
    except RuntimeError as problem:
        sys.exit(f"error: {problem}")
