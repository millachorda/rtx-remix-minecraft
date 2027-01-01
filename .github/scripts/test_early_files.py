"""Checks early_files.py against a pretend Discord. Run: python .github/scripts/test_early_files.py"""
import unittest
from datetime import datetime, timezone

import early_files as ef

NOW = datetime(2027, 1, 2, tzinfo=timezone.utc)
FORUM = "100000000000000001"


class Discord:
    def __init__(self):
        self.threads, self.messages, self.next = [], {}, 1

    def __call__(self, method, path, data=None, file=None):
        if path == "/users/@me":
            return {"id": "bot"}
        if path.endswith("/threads/active"):
            return {"threads": [t for t in self.threads if not t["thread_metadata"]["archived"]]}
        if "/threads/archived/public" in path:
            return {"threads": [t for t in self.threads if t["thread_metadata"]["archived"]], "has_more": False}
        if method == "POST" and path == f"/channels/{FORUM}/threads":
            self.next += 1
            self.threads.append({"id": str(self.next), "name": data["name"], "parent_id": FORUM,
                                 "thread_metadata": {"archived": False, "archive_timestamp": "x"}})
            self.messages[str(self.next)] = [{"id": "0", "author": {"id": "bot"}, "content": data["message"]["content"], "file": None}]
            return {}
        parts = path.split("?")[0].split("/")
        thread = parts[2]
        if method == "GET":
            return self.messages[thread]
        if method == "PATCH" and len(parts) == 3:
            next(t for t in self.threads if t["id"] == thread)["thread_metadata"]["archived"] = data["archived"]
            return {}
        assert not next(t for t in self.threads if t["id"] == thread)["thread_metadata"]["archived"], "wrote to a sleeping post"
        if method == "POST":
            self.next += 1
            self.messages[thread].append({"id": str(self.next), "author": {"id": "bot"}, "content": data["content"], "file": file})
        else:
            next(m for m in self.messages[thread] if m["id"] == parts[4]).update(content=data["content"], file=file)
        return {}


class EarlyFiles(unittest.TestCase):
    def setUp(self):
        self.discord = Discord()

    def put(self, loader, content, version="26.4.1"):
        return ef.put(self.discord, FORUM, version, loader, f"RTX-Remix-{version}-{loader}.jar", content, NOW)

    def test_posts_are_made_once(self):
        self.assertEqual(2, ef.prepare(self.discord, FORUM, ["1.18", "26.4.1"]))
        self.discord.threads[0]["thread_metadata"]["archived"] = True
        self.assertEqual(0, ef.prepare(self.discord, FORUM, ["1.18", "26.4.1"]))

    def test_a_new_build_replaces_only_its_own_loader(self):
        ef.prepare(self.discord, FORUM, ["26.4.1"])
        self.assertFalse(self.put("forge", b"a"))
        self.assertFalse(self.put("neoforge", b"b"))
        self.discord.threads[0]["thread_metadata"]["archived"] = True
        self.assertTrue(self.put("forge", b"c"))
        guide, forge, neoforge = self.discord.messages[self.discord.threads[0]["id"]]
        self.assertIsNone(guide["file"])
        self.assertEqual([b"c", b"b"], [forge["file"][1], neoforge["file"][1]])

    def test_other_peoples_messages_are_left_alone(self):
        ef.prepare(self.discord, FORUM, ["26.4.1"])
        thread = self.discord.threads[0]["id"]
        self.discord.messages[thread].append({"id": "77", "author": {"id": "someone"}, "content": "**Fabric** please", "file": None})
        self.assertFalse(self.put("fabric", b"a"))
        self.assertIsNone(self.discord.messages[thread][1]["file"])

    def test_refuses_what_discord_would_refuse(self):
        ef.prepare(self.discord, FORUM, ["26.4.1"])
        with self.assertRaises(RuntimeError):
            self.put("fabric", b"x" * (ef.LIMIT + 1))
        with self.assertRaises(RuntimeError):
            self.put("fabric", b"x", version="1.20")

    def test_the_attached_file_travels_unchanged(self):
        content = bytes(range(256))
        raw, kind = ef.body({"content": "hi"}, ("a.jar", content))
        mark = kind.split("boundary=")[1].encode()
        self.assertEqual(content, raw.split(b"--" + mark)[2].split(b"\r\n\r\n", 1)[1][:-2])
        self.assertLessEqual(len(ef.GUIDE.format(version="1.21.11")), 2000)


if __name__ == "__main__":
    unittest.main()
