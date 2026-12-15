"""Signs a built UPhone jar for a GitHub release.

Usage: python tools/sign_release.py KEY.pem uphone-2.2.0.jar [OUT_DIR]

Writes OUT_DIR (default build/release) /uphone-VERSION-mcGAME.jar and the same name + .sig (the raw 64 bytes of Ed25519
over the whole jar). Upload both to the release. Version and game are read from the jar's fabric.mod.json.
Needs: pip install cryptography
"""
import getpass
import json
import os
import re
import shutil
import sys
import zipfile

from cryptography.hazmat.primitives import serialization


def main():
    if len(sys.argv) not in (3, 4):
        sys.exit(__doc__)
    key_path, jar = sys.argv[1], sys.argv[2]
    out = sys.argv[3] if len(sys.argv) == 4 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "build", "release")
    with zipfile.ZipFile(jar) as z:
        meta = json.loads(z.read("fabric.mod.json"))
    version = meta["version"]
    game = re.search(r"\d+(?:\.\d+)+", str(meta["depends"]["minecraft"])).group(0)
    if not re.fullmatch(r"\d+(\.\d+){1,3}", version):
        sys.exit("The version %r is not plain dotted digits; the game will not take it as an update." % version)
    with open(key_path, "rb") as f:
        key = serialization.load_pem_private_key(f.read(), getpass.getpass("Key password: ").encode("utf-8"))
    os.makedirs(out, exist_ok=True)
    name = "uphone-%s-mc%s.jar" % (version, game)
    target = os.path.join(out, name)
    shutil.copyfile(jar, target)
    with open(target, "rb") as f:
        data = f.read()
    signature = key.sign(data)
    with open(target + ".sig", "wb") as f:
        f.write(signature)
    key.public_key().verify(signature, data)
    print("Signed:", target, "and", target + ".sig")


if __name__ == "__main__":
    main()
