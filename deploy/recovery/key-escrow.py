#!/usr/bin/env python3
"""Local OpenPGP envelope utility. Paths only on CLI; never prints key material."""
import contextlib
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import stat
import subprocess
import sys
import tempfile


def private_file(path):
    path = Path(path)
    st = path.lstat()
    if not stat.S_ISREG(st.st_mode) or st.st_uid != os.getuid() or st.st_mode & 0o077:
        raise ValueError("private input required")
    return path


def key_bytes(raw):
    data = base64.b64decode(raw.strip(), validate=True)
    if len(data) != 32:
        raise ValueError("key format")
    return data


@contextlib.contextmanager
def isolated_home():
    with tempfile.TemporaryDirectory(prefix="evagita-escrow-") as home:
        os.chmod(home, 0o700)
        try:
            yield home
        finally:
            subprocess.run(["gpgconf", "--homedir", home, "--kill", "gpg-agent"],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("action", choices=["seal", "recover"])
    p.add_argument("--input", required=True)
    p.add_argument("--output", required=True)
    p.add_argument("--passphrase-file", required=True)
    args = p.parse_args()
    temporary = None
    try:
        os.umask(0o077)
        source = private_file(args.input)
        password = private_file(args.passphrase_file)
        if len(password.read_bytes().strip()) < 32:
            raise ValueError("unlock material too short")
        destination = Path(args.output)
        parent = destination.parent
        st = parent.stat()
        if st.st_uid != os.getuid() or st.st_mode & 0o077 or destination.exists() or destination.is_symlink():
            raise ValueError("private new destination required")
        with isolated_home() as home:
            with source.open("rb") as inp, password.open("rb") as unlock:
                if args.action == "seal":
                    raw = inp.read()
                    digest = hashlib.sha256(key_bytes(raw)).hexdigest()
                    envelope = json.dumps({"version": 1, "key": raw.decode().strip(), "sha256": digest}).encode()
                else:
                    envelope = inp.read()
                command = ["gpg", "--homedir", home, "--batch", "--no-tty", "--pinentry-mode", "loopback",
                           "--no-symkey-cache", "--passphrase-fd", str(unlock.fileno())]
                if args.action == "seal":
                    command += ["--symmetric", "--cipher-algo", "AES256", "--compress-algo", "none"]
                else:
                    command += ["--decrypt"]
                result = subprocess.run(command, input=envelope, stdout=subprocess.PIPE,
                                        stderr=subprocess.DEVNULL, pass_fds=(unlock.fileno(),), check=False)
                if result.returncode:
                    raise ValueError("escrow authentication failed")
                output = result.stdout
                if args.action == "recover":
                    restored = json.loads(output)
                    decoded = key_bytes(restored["key"].encode())
                    if restored["version"] != 1 or hashlib.sha256(decoded).hexdigest() != restored["sha256"]:
                        raise ValueError("escrow identity failed")
                    output = (restored["key"] + "\n").encode()
                fd, temporary = tempfile.mkstemp(prefix=".escrow-", dir=parent)
                with os.fdopen(fd, "wb") as f:
                    f.write(output)
                    f.flush()
                    os.fsync(f.fileno())
                os.link(temporary, destination)  # Never overwrite an existing file.
                os.unlink(temporary)
                temporary = None
        print("PASS escrow " + args.action + "; private output created; values redacted")
        return 0
    except Exception:
        print("FAIL escrow operation; verify destination; values redacted", file=sys.stderr)
        return 1
    finally:
        if temporary is not None:
            Path(temporary).unlink(missing_ok=True)


if __name__ == "__main__":
    sys.exit(main())
