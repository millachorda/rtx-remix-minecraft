"""Uploads one finished JAR to Modrinth or CurseForge.

stores.py --matrix NAMES        prints the job matrix for the JAR names in that file, one per line
stores.py SITE JAR VERSION NOTES [--check]   uploads JAR; --check only asks the site whether it would fit

Tokens come from MODRINTH_TOKEN and CURSEFORGE_TOKEN and never reach the log or the command line.
"""
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.request
import zipfile

AGENT = "millachorda/rtx-remix-minecraft"
MODRINTH = "https://api.modrinth.com/v2"
MODRINTH_PROJECT = "rtx-remix-community-port"
MODRINTH_FABRIC_API = "P7dR8mSH"
CURSEFORGE = "https://minecraft.curseforge.com/api"
CURSEFORGE_PROJECT = os.environ.get("CURSEFORGE_PROJECT", "")
SITES = {"modrinth": "MODRINTH_TOKEN", "curseforge": "CURSEFORGE_TOKEN"}
LIMIT = 500 * 1024 * 1024  # Modrinth's own limit for one file
NAME = re.compile(r"RTX-Remix-(\d+(?:\.\d+)+)-(Fabric|Forge|NeoForge)\.jar")


def target(name):
    """(Minecraft version, loader) of a JAR name, or None when it is another file."""
    match = NAME.fullmatch(name)
    return match.groups() if match else None


def matrix(names, sites):
    jars = sorted({n for n in names if target(n)}, key=lambda n: ([int(p) for p in target(n)[0].split(".")], target(n)[1]))
    return {"include": [{"site": site, "jar": jar} for site in sites for jar in jars]}


def modrinth_data(project, jar, version, notes):
    minecraft, loader = target(jar)
    return {
        "project_id": project,
        "name": f"{version} for Minecraft {minecraft} ({loader})",
        "version_number": f"{version}+mc{minecraft}-{loader.lower()}",
        "changelog": notes,
        "dependencies": [{"project_id": MODRINTH_FABRIC_API, "dependency_type": "required"}] if loader == "Fabric" else [],
        "game_versions": [minecraft],
        "version_type": "release",
        "loaders": [loader.lower()],
        "featured": False,
        "status": "listed",
        "environment": "client_only",
        "file_parts": ["file"],
        "primary_file": "file",
    }


def curseforge_data(jar, version, notes):
    minecraft, loader = target(jar)
    data = {
        "changelog": notes,
        "changelogType": "markdown",
        "displayName": f"{version} for Minecraft {minecraft} ({loader})",
        "gameVersionNames": [minecraft, loader, "Client"],
        "releaseType": "release",
    }
    if loader == "Fabric":
        data["relations"] = {"projects": [{"slug": "fabric-api", "type": "requiredDependency"}]}
    return data


def get(url, header, token):
    request = urllib.request.Request(url, headers={"User-Agent": AGENT, header: token})
    with urllib.request.urlopen(request, timeout=60) as answer:
        return json.load(answer)


def send(url, header, token, field, data, jar):
    """Posts the form with curl, which streams the file instead of holding it in memory."""
    with tempfile.TemporaryDirectory() as folder:
        form = os.path.join(folder, "form.json")
        with open(form, "w", encoding="utf-8") as out:
            json.dump(data, out)
        result = subprocess.run(
            ["curl", "-sS", "--max-time", "1500", "-K", "-", "-A", AGENT, "-w", "\n%{http_code}",
             "-F", f"{field}=<{form};type=application/json",
             "-F", f"file=@{jar};type=application/java-archive", url],
            input=f'header = "{header}: {token}"\n', capture_output=True, text=True)
    body, _, code = result.stdout.rpartition("\n")
    if result.returncode or code != "200":
        # No second try here: a lost answer may hide a finished upload, and a repeat would leave it twice.
        raise OSError(f"The site answered {code or 'nothing'}: {body[:600]} {result.stderr[:300]}")
    return json.loads(body)


def main(args):
    if args[0] == "--matrix":
        sites = [site for site, secret in SITES.items() if os.environ.get(secret)]
        if not sites:
            sys.exit("Neither MODRINTH_TOKEN nor CURSEFORGE_TOKEN is set")
        with open(args[1], encoding="utf-8") as names:
            found = matrix(names.read().split(), sites)
        if not found["include"]:
            sys.exit("No JAR to upload")
        print(json.dumps(found))
        return
    site, jar, version, notes_file = args[:4]
    check = "--check" in args
    token = os.environ[SITES[site]].strip()
    name = os.path.basename(jar)
    minecraft, loader = target(name)
    with open(notes_file, encoding="utf-8") as file:
        notes = file.read()
    if not notes.strip():
        sys.exit("The release notes are empty")
    if os.path.getsize(jar) > LIMIT:
        sys.exit(f"{name} is larger than 500 MiB")
    if site == "modrinth":
        project = get(f"{MODRINTH}/project/{MODRINTH_PROJECT}", "Authorization", token)["id"]
        data = modrinth_data(project, name, version, notes)

        def there():
            found = get(f"{MODRINTH}/project/{project}/version?include_changelog=false", "Authorization", token)
            return any(v["version_number"] == data["version_number"] for v in found)

        if there():
            print(f"{name}: already there")
            return
        known = {v["version"] for v in get(f"{MODRINTH}/tag/game_version", "Authorization", token)}
        call = (f"{MODRINTH}/version", "Authorization", token, "data")
    else:
        if not CURSEFORGE_PROJECT:
            sys.exit("CURSEFORGE_PROJECT is not set")
        with zipfile.ZipFile(jar) as content:
            programs = [n for n in content.namelist() if n.lower().endswith((".exe", ".bat", ".cmd"))]
        if programs:
            sys.exit(f"CurseForge refuses programs inside a JAR: {programs}")
        data = curseforge_data(name, version, notes)
        known = {v["name"] for v in get(f"{CURSEFORGE}/game/versions", "X-Api-Token", token)}
        if not {loader, "Client"} <= known:
            sys.exit(f"CurseForge does not know {loader} or Client")
        call = (f"{CURSEFORGE}/projects/{CURSEFORGE_PROJECT}/upload-file", "X-Api-Token", token, "metadata")
    if minecraft not in known:
        sys.exit(f"{site} does not know Minecraft {minecraft}")
    if check:
        print(f"{name}: would fit")
        return
    try:
        print(f"{name}: uploaded as {send(*call, data, jar)['id']}")
    except OSError as error:
        print(error)
        # Modrinth often stops waiting (524) and still finishes the upload, so its list decides.
        for _ in range(10 if site == "modrinth" else 0):
            time.sleep(30)
            if there():
                print(f"{name}: it arrived")
                return
        sys.exit(1)


if __name__ == "__main__":
    main(sys.argv[1:])
