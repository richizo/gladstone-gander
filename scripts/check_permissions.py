"""Fail when the APK asks for a permission the project did not promise."""

import os
import re
import subprocess
import sys
from pathlib import Path

# incluir uma permissão aqui muda a promessa de privacidade do site e do README
ALLOWED = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.REQUEST_INSTALL_PACKAGES",
    "io.github.richizo.gander.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
}


def unexpected(dump):
    if not re.search(r"^package: ", dump, re.MULTILINE):
        raise ValueError("Not an aapt2 permission dump.")
    requested = re.findall(r"^uses-permission[^:]*: name='([^']+)'", dump, re.MULTILINE)
    return sorted(set(requested) - ALLOWED)


def newest_aapt2():
    tools = Path(os.environ["ANDROID_HOME"], "build-tools").glob("*/aapt2")
    return max(tools, key=lambda path: tuple(map(int, re.findall(r"\d+", path.parent.name))))


def check(apk):
    dump = subprocess.run(
        [str(newest_aapt2()), "dump", "permissions", str(apk)],
        check=True,
        text=True,
        stdout=subprocess.PIPE,
    ).stdout
    extra = unexpected(dump)
    if extra:
        raise ValueError(f"{Path(apk).name} asks for unexpected permissions: {', '.join(extra)}")


if __name__ == "__main__":
    try:
        check(sys.argv[1])
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        sys.exit(f"Permission check failed: {error}")
    print("Permissions match the allowed list.")
