"""Gives GitHub sponsors what their tier promises: Discord roles, README names, votes and thanks.

A sponsor opens the "Sponsor rewards" issue form, so GitHub itself proves who they are. Every run compares
what each linked person should have with what they have. Any error stops the run before a role is touched.
The logs of a public repository are public: print counts only, never names or ids.
"""
import base64
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone

REPO = "millachorda/rtx-remix-minecraft"
GUILD = "1588315689020825655"
APPLICATION = "1588498897892937773"
VOTES = "1588359818375209201"
LABEL = "sponsor-claim"
BOT = "github-actions[bot]"
EARLY_ACCESS_OPEN = False  # turn on together with the $10 tier
ROLES = ("Supporter", "Early Access", "Big Supporter", "Project Sponsor")
# Patreon's own bot gives and removes these. They are only read here, best first: (role, README list).
PATREON = (("Patreon Project Sponsor", "top"), ("Patreon Big Supporter", "big"), ("Patreon Priority", "all"),
           ("Patreon Early Access", "all"), ("Patreon Voter", "all"), ("Patreon Supporter", "all"))
DOUBLE = ("Big Supporter", "Patreon Priority", "Patreon Big Supporter", "Patreon Project Sponsor")
NAMES = "1588599625340813342"  # the channel where Patreon members choose to appear in the README
ASK = "**Want your name in the README?**"
MONTH = timedelta(days=31)
START, END = "<!-- sponsors:start -->", "<!-- sponsors:end -->"
QUERY = """query($after:String){viewer{sponsorshipsAsMaintainer(first:100,after:$after,includePrivate:true,activeOnly:false){
pageInfo{hasNextPage endCursor} nodes{isActive isOneTimePayment privacyLevel createdAt tierSelectedAt
tier{monthlyPriceInCents} sponsorEntity{... on User{databaseId login}}}}}}"""


def when(text):
    return datetime.fromisoformat(text.replace("Z", "+00:00"))


def rewards(s, now):
    """(Discord roles, README list or None, may suggest an idea, thanked in every release) for one sponsorship."""
    dollars = ((s.get("tier") or {}).get("monthlyPriceInCents") or 0) / 100
    if s["isOneTimePayment"]:
        dollars = max(dollars, 5)  # GitHub may forget the tier of an old payment
        fresh = now - when(s["tierSelectedAt"] or s["createdAt"]) < MONTH
        top, big, idea, listed = dollars >= 100 and fresh, dollars >= 50 and fresh, dollars >= 25 and fresh, dollars >= 50
        early = False
    else:
        if not s["isActive"] or dollars < 3:
            return set(), None, False, False
        top, big, idea, early = dollars >= 100, dollars >= 50, dollars >= 50, dollars >= 10 and EARLY_ACCESS_OPEN
        listed = big
    roles = {"Supporter"}
    roles |= {"Early Access"} if early else set()
    roles |= {"Big Supporter"} if big else set()
    roles |= {"Project Sponsor"} if top else set()
    return roles, "top" if top else "big" if listed else "all", idea, top and not s["isOneTimePayment"]


def field(body, title):
    """The answer under one heading of an issue form."""
    found = re.search(rf"^### {re.escape(title)}\s*\n(.*?)(?=^### |\Z)", (body or "").replace("\r", ""), re.S | re.M)
    text = found[1].strip() if found else ""
    return "" if text == "_No response_" else text


def plain(name):
    """A Discord name in bold, without its @ so that GitHub does not notify a stranger."""
    return "**" + name[1:].replace("_", "\\_") + "**"


def link(name):
    return plain(name) if name[0] == "@" else f"[{name}](https://github.com/{name})"


def readme_block(people, spanish):
    """people: (login, list name), with @ before a Discord name. Only account names and GitHub pictures go in."""
    if not people:
        return f"{START}\n{END}"
    names = {"top": "", "big": "**Big Supporters:** ", "all": "**Supporters:** "}
    lines = ["## Patrocinadores" if spanish else "## Sponsors", "",
             "Gracias por hacer posible este proyecto." if spanish else "Thank you for making this project possible.", ""]
    for kind in names:
        group = sorted({p for p, k in people if k == kind}, key=lambda p: p.lstrip("@").lower())
        if group and kind == "top":
            lines += [" ".join(plain(p) if p[0] == "@" else f'<a href="https://github.com/{p}"><img src="https://github.com/{p}.png?size=96" width="64" alt="{p}"></a>'
                               for p in group), ""]
        elif group:
            lines += [names[kind] + ", ".join(link(p) for p in group), ""]
    return "\n".join([START, *lines, END])


def put_block(text, block):
    """Replaces the sponsors block, or adds it before the licence."""
    if START in text and END in text:
        return text[:text.index(START)] + block + text[text.index(END) + len(END):]
    at = re.search(r"^## (License|Licencia)", text, re.M)
    return text if not at else text[:at.start()] + block + "\n\n" + text[at.start():]


class Sync:
    def __init__(self, sponsors, gh, discord, now):
        self.sponsors, self.gh, self.discord, self.now = sponsors, gh, discord, now

    def pages(self, path):
        out, page = [], 1
        while True:
            part = self.gh("GET", f"{path}{'&' if '?' in path else '?'}per_page=100&page={page}")
            out += part
            if len(part) < 100:
                return out
            page += 1

    def say(self, number, text):
        self.gh("POST", f"/repos/{REPO}/issues/{number}/comments", {"body": text})

    def close(self, number):
        self.gh("PATCH", f"/repos/{REPO}/issues/{number}", {"state": "closed"})

    def run(self):
        sponsored = {}
        for s in self.sponsors:
            if (s.get("sponsorEntity") or {}).get("databaseId"):
                sponsored[s["sponsorEntity"]["databaseId"]] = s
        links, every, ideas, waiting = {}, set(), {}, []
        for issue in sorted(self.pages(f"/repos/{REPO}/issues?labels={LABEL}&state=all"), key=lambda i: i["number"]):
            if "pull_request" in issue:
                continue
            author = issue["user"]["id"]
            notes = [c["body"] for c in self.pages(f"/repos/{REPO}/issues/{issue['number']}/comments") if c["user"]["login"] == BOT]
            mark = next((m for m in (re.search(r"<!-- link discord=(\d+) readme=(yes|no) idea=(\S+) -->", n) for n in notes) if m), None)
            if mark:
                links[author] = (mark[1], mark[2] == "yes")
                every.add(mark[1])
                if mark[3] != "no":
                    ideas[author] = when(mark[3])
            elif issue["state"] == "open":
                waiting.append((issue, notes))
        if links and not sponsored:
            raise RuntimeError("GitHub returned no sponsorships although some are linked: nothing was changed")

        for issue, notes in waiting:
            self.claim(issue, notes, sponsored, links, every, ideas)

        wanted = {person: set() for person in every}
        for author, (person, _) in links.items():
            if author in sponsored:
                wanted[person] |= rewards(sponsored[author], self.now)[0]
        changed = self.roles(wanted)
        self.seen = {}
        self.scores()
        self.patrons = self.patreon_names()
        shown = [(sponsored[a]["sponsorEntity"]["login"], rewards(sponsored[a], self.now)[1]) for a, (_, public) in links.items()
                 if public and a in sponsored and sponsored[a]["privacyLevel"] == "PUBLIC"]
        self.readmes([p for p in shown if p[1]] + self.patrons)
        self.linked, self.sponsored = links, sponsored
        print(f"linked {len(links)}, role changes {changed}")

    def claim(self, issue, notes, sponsored, links, every, ideas):
        number, author = issue["number"], issue["user"]["id"]
        s = sponsored.get(author)
        roles, _, may_suggest, _ = rewards(s, self.now) if s else (set(), None, False, False)
        if not roles:
            self.say(number, "I can't find an active sponsorship for this account. If you have just paid, wait a few minutes and "
                             "send the form again. You can also open a ticket on Discord.")
            self.close(number)
            return
        name = field(issue["body"], "Discord user name").lstrip("@").lower()
        found = [m for m in self.discord("GET", f"/guilds/{GUILD}/members/search?limit=20&query={urllib.parse.quote(name)}")
                 if m["user"]["username"].lower() == name and not m["user"].get("bot")] if name else []
        if not found:
            if not any("<!-- wait -->" in n for n in notes):
                self.say(number, "I can't find that user name on the Discord server. Join it first: https://discord.gg/UpkzcJmt47 "
                                 "If the name is wrong, edit this issue. I try again every hour.\n<!-- wait -->")
            return
        person = found[0]["user"]["id"]
        public = field(issue["body"], "Show my GitHub name in the README").lower().startswith("yes")
        idea = re.sub(r"\s+", " ", re.sub(r"\S*(://|www\.|discord\.gg)\S*", "", field(issue["body"], "An idea for the vote")))[:300].strip()
        used = "no"
        if idea and may_suggest and self.now - ideas.get(author, self.now - MONTH) >= MONTH:
            sent = self.discord("POST", f"/channels/{VOTES}/messages",
                                {"content": f"**Idea from a supporter:** {idea}\nReact with 👍 to vote.", "allowed_mentions": {"parse": []}})
            self.discord("PUT", f"/channels/{VOTES}/messages/{sent['id']}/reactions/{urllib.parse.quote('👍')}/@me")
            used = self.now.strftime("%Y-%m-%dT%H:%M:%SZ")
        self.say(number, "Thank you! Your rewards are linked, and they update on their own from now on.\n"
                         f"<!-- link discord={person} readme={'yes' if public else 'no'} idea={used} -->")
        self.close(number)
        links[author] = (person, public)
        every.add(person)

    def roles(self, wanted):
        ids = {r["name"]: r["id"] for r in self.discord("GET", f"/guilds/{GUILD}/roles")}
        self.names = {i: name for name, i in ids.items() if name in ROLES or name.startswith("Patreon ")}
        managed = {ids[name] for name in ROLES}  # a missing role stops the run
        plan = []
        for person, names in wanted.items():
            member = self.discord("GET", f"/guilds/{GUILD}/members/{person}")
            if member is not None:
                have, want = managed & set(member["roles"]), {ids[n] for n in names}
                plan += [("PUT", person, r) for r in want - have] + [("DELETE", person, r) for r in have - want]
        for method, person, role in plan:
            self.discord(method, f"/guilds/{GUILD}/members/{person}/roles/{role}")
        return len(plan)

    def role_names(self, person):
        """The names of the reward roles a person has now; empty once they leave the server."""
        if person not in self.seen:
            member = self.discord("GET", f"/guilds/{GUILD}/members/{person}")
            self.seen[person] = {self.names[r] for r in member["roles"] if r in self.names} if member else set()
        return self.seen[person]

    def patreon_names(self):
        """(@name, README list) of each Patreon member who reacted to the bot's message. Without the role, the name goes."""
        if not NAMES:
            return []
        check = urllib.parse.quote("✅")
        asked = next((m for m in self.discord("GET", f"/channels/{NAMES}/messages?limit=50")
                      if m["author"].get("bot") and m["content"].startswith(ASK)), None)
        if not asked:
            asked = self.discord("POST", f"/channels/{NAMES}/messages", {"allowed_mentions": {"parse": []}, "content":
                                 f"{ASK}\nReact with ✅ to show your Discord name there. Remove the reaction to take it off. "
                                 "It can take up to an hour.\nThis is for Patreon members. On GitHub Sponsors you choose it in the form."})
            self.discord("PUT", f"/channels/{NAMES}/messages/{asked['id']}/reactions/{check}/@me")
        people, after = [], "0"
        while after:
            part = self.discord("GET", f"/channels/{NAMES}/messages/{asked['id']}/reactions/{check}?limit=100&after={after}")
            for user in part:
                kind = None if user.get("bot") else next((k for role, k in PATREON if role in self.role_names(user["id"])), None)
                if kind and re.fullmatch(r"[a-z0-9_.]{2,32}", user["username"]):
                    people.append(("@" + user["username"], kind))
            after = part[-1]["id"] if len(part) == 100 else None
        return people

    def post_idea(self, text):
        """An idea a Patreon member sent in a message: the owner passes it on, and it is voted on like the others."""
        text = re.sub(r"\s+", " ", text).strip()[:300]
        sent = self.discord("POST", f"/channels/{VOTES}/messages", {"allowed_mentions": {"parse": []}, "content":
                            f"**Idea from a supporter:** {text}\nReact with 👍 to vote."})
        self.discord("PUT", f"/channels/{VOTES}/messages/{sent['id']}/reactions/{urllib.parse.quote('👍')}/@me")

    def scores(self):
        """Some tiers vote double: the total is written under each idea."""
        for message in self.discord("GET", f"/channels/{VOTES}/messages?limit=50"):
            if not message["author"].get("bot") or not message["content"].startswith("**Idea from a supporter:**"):
                continue
            voters = self.discord("GET", f"/channels/{VOTES}/messages/{message['id']}/reactions/{urllib.parse.quote('👍')}?limit=100")
            total = sum(2 if self.role_names(v["id"]) & set(DOUBLE) else 1 for v in voters if not v.get("bot"))
            text = message["content"].split("\nScore:")[0] + (f"\nScore: {total}" if total else "")
            if text != message["content"]:
                self.discord("PATCH", f"/channels/{VOTES}/messages/{message['id']}", {"content": text, "allowed_mentions": {"parse": []}})

    def readmes(self, people):
        for name in ("README.md", "README.es.md"):
            file = self.gh("GET", f"/repos/{REPO}/contents/{name}")
            old = base64.b64decode(file["content"]).decode("utf-8")
            new = put_block(old, readme_block(people, ".es." in name)) if people or START in old else old
            if new != old:
                self.gh("PUT", f"/repos/{REPO}/contents/{name}", {"message": "docs: update the sponsors list", "sha": file["sha"],
                                                                  "content": base64.b64encode(new.encode("utf-8")).decode()})

    def thank(self, tag):
        """Adds the promised thanks to a new release. Runs after run()."""
        releases = [r for r in self.gh("GET", f"/repos/{REPO}/releases?per_page=100") if r["tag_name"] != "mods" and not r["draft"]]
        release = next((r for r in releases if r["tag_name"] == tag), None)
        if not release or START in (release["body"] or ""):
            return
        before = max((when(r["published_at"]) for r in releases if when(r["published_at"]) < when(release["published_at"])),
                     default=when("2000-01-01T00:00:00Z"))
        names = set()
        for author, (_, public) in self.linked.items():
            s = self.sponsored.get(author)
            if s and public and s["privacyLevel"] == "PUBLIC":
                new = s["isOneTimePayment"] and ((s.get("tier") or {}).get("monthlyPriceInCents") or 0) >= 2500 \
                    and when(s["tierSelectedAt"] or s["createdAt"]) > before
                if new or rewards(s, self.now)[3]:
                    names.add(s["sponsorEntity"]["login"])
        names |= {name for name, kind in self.patrons if kind == "top"}
        if names:
            line = "Thanks / Gracias: " + ", ".join(link(n) for n in sorted(names, key=lambda n: n.lstrip("@").lower()))
            self.gh("PATCH", f"/repos/{REPO}/releases/{release['id']}", {"body": f"{release['body'] or ''}\n\n{START}\n{line}\n{END}\n"})


def token_problem(token):
    """What is wrong with the shape of a bot token, without showing any of it. Its first part is the public application id."""
    parts = token.split(".")
    if len(parts) != 3 or not re.fullmatch(r"[\w.-]{50,100}", token, re.A):
        return "DISCORD_TOKEN is not a bot token: copy it from the Bot page, after Reset Token"
    try:
        owner = base64.urlsafe_b64decode(parts[0] + "=" * (-len(parts[0]) % 4)).decode("ascii", "replace")
    except ValueError:
        owner = ""
    return "" if owner == APPLICATION else "DISCORD_TOKEN belongs to another application, or a part is missing"


def caller(base, headers, token):
    def call(method, path, data=None):
        for _ in range(5):
            request = urllib.request.Request(base + path, None if data is None else json.dumps(data).encode(),
                                             {"Content-Type": "application/json", "Content-Length": "0", **headers} if data is None and method == "PUT"
                                             else {"Content-Type": "application/json", **headers}, method=method)
            try:
                with urllib.request.urlopen(request, timeout=30) as answer:
                    raw = answer.read()
                    return json.loads(raw) if raw else {}
            except urllib.error.HTTPError as error:
                if error.code == 404 and method == "GET" and re.search(r"/members/\d+$", path):
                    return None  # left the server
                if error.code == 401:
                    raise RuntimeError(f"{token} was refused: save it again") from None
                if error.code != 429:
                    raise RuntimeError(f"{method} failed with {error.code}") from None  # the path holds ids
                time.sleep(min(float(error.headers.get("Retry-After") or 2), 60))
        raise RuntimeError("rate limited")
    return call


def sponsorships(token):
    call, after, out = caller("https://api.github.com", {"Authorization": f"Bearer {token}"}, "SPONSORS_TOKEN"), None, []
    while True:
        answer = call("POST", "/graphql", {"query": QUERY, "variables": {"after": after}})
        if answer.get("errors"):
            raise RuntimeError("GitHub refused the sponsors query: check SPONSORS_TOKEN")
        page = answer["data"]["viewer"]["sponsorshipsAsMaintainer"]
        out += page["nodes"]
        if not page["pageInfo"]["hasNextPage"]:
            return out
        after = page["pageInfo"]["endCursor"]


def main():
    sponsor, bot = (os.environ.get(name, "").strip() for name in ("SPONSORS_TOKEN", "DISCORD_TOKEN"))
    if not sponsor or not bot:
        print("SPONSORS_TOKEN or DISCORD_TOKEN is not set: nothing to do")
        return
    if problem := token_problem(bot):
        raise RuntimeError(problem)
    gh = caller("https://api.github.com", {"Authorization": f"Bearer {os.environ['GITHUB_TOKEN']}", "Accept": "application/vnd.github+json"}, "GITHUB_TOKEN")
    discord = caller("https://discord.com/api/v10", {"Authorization": f"Bot {bot}", "User-Agent": f"DiscordBot (https://github.com/{REPO}, 1)"}, "DISCORD_TOKEN")
    sync = Sync(sponsorships(sponsor), gh, discord, datetime.now(timezone.utc))
    sync.run()
    if os.environ.get("IDEA", "").strip():
        sync.post_idea(os.environ["IDEA"])
    if os.environ.get("RELEASE_TAG"):
        sync.thank(os.environ["RELEASE_TAG"])


if __name__ == "__main__":
    try:
        main()
    except RuntimeError as problem:
        sys.exit(str(problem))
