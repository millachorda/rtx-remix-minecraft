"""Checks sponsors.py against a pretend GitHub and Discord. Run: python .github/scripts/test_sponsors.py"""
import base64
import re
import unittest
import urllib.parse
from datetime import datetime, timedelta, timezone

import sponsors as sp

NOW = datetime(2027, 3, 1, tzinfo=timezone.utc)
IDS = {"Supporter": "1", "Early Access": "2", "Big Supporter": "3", "Project Sponsor": "4", "Moderator": "9",
       **{role: str(20 + n) for n, (role, _) in enumerate(sp.PATREON)}}


def paid(user, dollars, once=False, days=1, active=True, privacy="PUBLIC"):
    date = (NOW - timedelta(days=days)).strftime("%Y-%m-%dT%H:%M:%SZ")
    return {"isActive": active, "isOneTimePayment": once, "privacyLevel": privacy, "createdAt": date, "tierSelectedAt": date,
            "tier": {"monthlyPriceInCents": dollars * 100} if dollars else None, "sponsorEntity": {"databaseId": user, "login": f"user{user}"}}


class World:
    """Just enough of both services for sponsors.py."""
    def __init__(self):
        self.issues, self.comments, self.members, self.messages, self.votes = [], {}, {}, [], {}
        self.files = {n: f"# Mod\n\n## {t}\n\nApache\n" for n, t in (("README.md", "License"), ("README.es.md", "Licencia"))}
        self.releases, self.writes = [], 0

    def ask(self, user, discord, public="Yes", idea="_No response_"):
        number = len(self.issues) + 1
        self.issues.append({"number": number, "state": "open", "user": {"id": user}, "body":
                            f"### Discord user name\n\n{discord}\n\n### Show my GitHub name in the README\n\n{public}\n\n### An idea for the vote\n\n{idea}"})
        self.comments[number] = []
        return self.issues[-1]

    def join(self, person, name, *roles):
        self.members[person] = {"user": {"id": person, "username": name}, "roles": [IDS[r] for r in roles]}

    def has(self, person):
        return {n for n, i in IDS.items() if i in self.members[person]["roles"]}

    def gh(self, method, path, data=None):
        self.writes += method != "GET"
        if m := re.search(r"/issues/(\d+)/comments", path):
            if method == "POST":
                self.comments[int(m[1])].append({"user": {"login": sp.BOT}, "body": data["body"]})
            return self.comments[int(m[1])]
        if m := re.search(r"/issues/(\d+)$", path):
            self.issues[int(m[1]) - 1].update(data)
        elif "/issues?" in path:
            return self.issues
        elif m := re.search(r"/contents/(.+)$", path):
            if method == "GET":
                return {"sha": "x", "content": base64.b64encode(self.files[m[1]].encode()).decode()}
            self.files[m[1]] = base64.b64decode(data["content"]).decode()
        elif "/releases?" in path:
            return self.releases
        elif "/releases/" in path:
            self.releases[0].update(data)
        return {}

    def discord(self, method, path, data=None):
        self.writes += method != "GET"
        if "/members/search" in path:
            query = urllib.parse.parse_qs(path.split("?")[1]).get("query", [""])[0]
            return [m for m in self.members.values() if m["user"]["username"].startswith(query)]
        if m := re.search(r"/members/(\d+)/roles/(\d+)$", path):
            (self.members[m[1]]["roles"].append if method == "PUT" else self.members[m[1]]["roles"].remove)(m[2])
        elif m := re.search(r"/members/(\d+)$", path):
            return self.members.get(m[1])
        elif path.endswith("/roles"):
            return [{"name": n, "id": i} for n, i in IDS.items()]
        elif "/reactions/" in path:
            return self.votes.get(path.split("/")[4], []) if method == "GET" else {}
        elif method == "POST":
            self.messages.append({"id": str(len(self.messages) + 1), "author": {"bot": True}, **data})
            return self.messages[-1]
        elif method == "PATCH":
            self.messages[int(path.split("/")[-1]) - 1].update(data)
        else:
            return self.messages
        return {}

    def run(self, *sponsorships, now=NOW):
        sync = sp.Sync(list(sponsorships), self.gh, self.discord, now)
        sync.run()
        return sync


class Sponsors(unittest.TestCase):
    def setUp(self):
        self.addCleanup(setattr, sp, "NAMES", sp.NAMES)
        sp.NAMES = ""  # each test that needs the channel sets its own
        self.w = World()
        self.w.join("100", "ana", "Moderator")

    def test_every_tier(self):
        for dollars, once, days, expect in ((2, False, 1, set()), (3, False, 90, {"Supporter"}), (5, True, 300, {"Supporter"}), (25, True, 1, {"Supporter"}),
                                            (50, False, 90, {"Supporter", "Big Supporter"}), (50, True, 30, {"Supporter", "Big Supporter"}),
                                            (50, True, 32, {"Supporter"}), (100, False, 90, {"Supporter", "Big Supporter", "Project Sponsor"}),
                                            (100, True, 32, {"Supporter"}), (0, True, 400, {"Supporter"})):
            self.assertEqual(sp.rewards(paid(1, dollars, once, days), NOW)[0], expect, (dollars, once, days))

    def test_roles_come_and_go_and_others_stay(self):
        self.w.ask(1, "@Ana")
        self.w.run(paid(1, 100))
        self.assertEqual(self.w.has("100"), {"Moderator", "Supporter", "Big Supporter", "Project Sponsor"})
        self.assertEqual(self.w.issues[0]["state"], "closed")
        self.assertIn('alt="user1"', self.w.files["README.md"])
        writes = self.w.writes
        self.w.run(paid(1, 100))
        self.assertEqual(self.w.writes, writes)  # nothing new: nothing written
        self.w.run(paid(1, 100, active=False))
        self.assertEqual(self.w.has("100"), {"Moderator"})
        self.assertNotIn("user1", self.w.files["README.md"])

    def test_one_time_ends_after_a_month(self):
        self.w.ask(1, "ana")
        self.w.run(paid(1, 50, once=True))
        self.w.run(paid(1, 50, once=True, active=False), now=NOW + timedelta(days=40))
        self.assertEqual(self.w.has("100"), {"Moderator", "Supporter"})
        self.assertIn("**Big Supporters:** [user1]", self.w.files["README.md"])

    def test_who_did_not_pay_gets_nothing(self):
        self.w.ask(2, "ana")
        self.w.run(paid(1, 100))
        self.assertEqual(self.w.has("100"), {"Moderator"})
        self.assertEqual(self.w.issues[0]["state"], "closed")

    def test_private_or_shy_sponsors_are_not_shown(self):
        self.w.join("200", "bob")
        self.w.ask(1, "ana")
        self.w.ask(2, "bob", public="No")
        self.w.run(paid(1, 50, privacy="PRIVATE"), paid(2, 50))
        self.assertNotIn("user", self.w.files["README.md"])
        self.assertIn("Supporter", self.w.has("200"))

    def test_waits_for_someone_who_has_not_joined(self):
        self.w.ask(3, "carla")
        self.w.run(paid(3, 3))
        self.w.run(paid(3, 3))
        self.assertEqual(len(self.w.comments[1]), 1)
        self.w.join("300", "carla")
        self.w.run(paid(3, 3))
        self.assertEqual(self.w.has("300"), {"Supporter"})

    def test_changing_discord_account_moves_the_roles(self):
        self.w.ask(1, "ana")
        self.w.run(paid(1, 3))
        self.w.join("200", "ana2")
        self.w.ask(1, "ana2")
        self.w.run(paid(1, 3))
        self.assertEqual((self.w.has("100"), self.w.has("200")), ({"Moderator"}, {"Supporter"}))

    def test_an_empty_answer_never_strips_roles(self):
        self.w.ask(1, "ana")
        self.w.run(paid(1, 3))
        with self.assertRaises(RuntimeError):
            self.w.run()
        self.assertIn("Supporter", self.w.has("100"))

    def test_ideas_and_double_votes(self):
        self.w.ask(1, "ana", idea="@everyone better rain https://evil.example/x")
        self.w.run(paid(1, 50))
        self.assertEqual(self.w.messages[0]["allowed_mentions"], {"parse": []})
        self.assertNotIn("evil", self.w.messages[0]["content"])
        self.w.votes["1"] = [{"id": "100"}, {"id": "555"}, {"id": "7", "bot": True}]
        self.w.ask(1, "ana", idea="again too soon")
        self.w.run(paid(1, 50))
        self.assertEqual(len(self.w.messages), 1)
        self.assertTrue(self.w.messages[0]["content"].endswith("\nScore: 3"))

    def patreon(self):
        """A patron of each kind, and someone who pays nothing, all react to the bot's message."""
        self.w.join("1", "top_one", "Patreon Project Sponsor", "Patreon Supporter")
        self.w.join("2", "first", "Patreon Supporter")
        self.w.join("3", "free")
        sp.NAMES = "77"
        self.w.run()
        self.assertEqual(len(self.w.messages), 1)
        self.w.votes["1"] = [{"id": i, "username": self.w.members[i]["user"]["username"]} for i in "123"] + [{"id": "9", "username": "x", "bot": True}]

    def test_patreon_names_follow_the_role(self):
        self.patreon()
        self.w.run()
        self.assertEqual(len(self.w.messages), 1)  # the question is asked once
        readme = self.w.files["README.md"]
        self.assertIn("**top\\_one**", readme)
        self.assertIn("**Supporters:** **first**", readme)
        self.assertNotIn("free", readme)
        self.assertEqual(self.w.has("1"), {"Patreon Project Sponsor", "Patreon Supporter"})  # Patreon's bot owns them
        self.w.members["1"]["roles"] = []
        self.w.run()
        self.assertNotIn("top", self.w.files["README.md"].split("Supporters")[0])
        self.w.votes["1"] = []
        self.w.run()
        self.assertNotIn("first", self.w.files["README.md"])

    def test_paying_in_both_places_keeps_both(self):
        self.w.join("100", "ana", "Patreon Supporter")
        self.w.ask(1, "ana")
        self.w.run(paid(1, 50))
        self.w.run(paid(1, 50, active=False))
        self.assertEqual(self.w.has("100"), {"Patreon Supporter"})

    def test_patreon_votes_and_ideas(self):
        self.w.join("1", "one", "Patreon Priority")
        self.w.join("2", "two", "Patreon Voter")
        self.w.run().post_idea("  better\nrain ")
        self.assertTrue(self.w.messages[0]["content"].startswith("**Idea from a supporter:** better rain\n"))
        self.w.votes["1"] = [{"id": "1"}, {"id": "2"}]
        self.w.run()
        self.assertTrue(self.w.messages[0]["content"].endswith("\nScore: 3"))

    def test_patreon_sponsors_are_thanked(self):
        self.patreon()
        self.w.releases = [{"id": 1, "tag_name": "v2", "draft": False, "body": "New", "published_at": "2027-02-28T12:00:00Z"}]
        self.w.run().thank("v2")
        self.assertIn("**top\\_one**", self.w.releases[0]["body"])
        self.assertNotIn("first", self.w.releases[0]["body"])

    def test_strangers_cannot_forge_the_link(self):
        issue = self.w.ask(2, "ana")
        self.w.comments[issue["number"]].append({"user": {"login": "user2"}, "body": "<!-- link discord=100 readme=yes idea=no -->"})
        self.w.run(paid(1, 100))
        self.assertEqual(self.w.has("100"), {"Moderator"})

    def test_token_shape(self):
        def token(app):
            return base64.urlsafe_b64encode(app.encode()).decode().rstrip("=") + ".AbCdEf." + "x" * 38
        self.assertEqual(sp.token_problem(token(sp.APPLICATION)), "")
        self.assertIn("another application", sp.token_problem(token("1" * 19)))
        for wrong in (sp.APPLICATION, "a" * 64, "\x16" + token(sp.APPLICATION), token(sp.APPLICATION) * 2):
            self.assertIn("not a bot token", sp.token_problem(wrong))

    def test_release_thanks_once(self):
        self.w.releases = [{"id": 1, "tag_name": "v2", "draft": False, "body": "New", "published_at": "2027-02-28T12:00:00Z"},
                           {"id": 0, "tag_name": "v1", "draft": False, "body": "", "published_at": "2027-01-01T00:00:00Z"}]
        self.w.ask(1, "ana")
        sync = self.w.run(paid(1, 25, once=True, days=5))
        sync.thank("v2")
        sync.thank("v2")
        self.assertEqual(self.w.releases[0]["body"].count("user1"), 2)  # the name and its link, once


if __name__ == "__main__":
    unittest.main()
