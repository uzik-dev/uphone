"""Creates the Ed25519 key pair that signs UPhone updates. Run it yourself, never an assistant.

Usage: python tools/make_update_key.py E:\\uphone-update-key.pem     (the path must be on a USB stick)

The secret key is written, under a password, straight to the path given and nowhere else. The public key is printed and
written to src/main/resources/assets/uphone/update_key.txt, which the mod is built with. Needs: pip install cryptography
"""
import base64
import ctypes
import getpass
import os
import sys

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey

KEY_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "uphone", "update_key.txt")
PHRASE = "I WROTE THE PASSWORD ON PAPER"


def removable(path):
    """True when the path is on a removable drive (Windows). Elsewhere the check cannot be made and the path is refused."""
    if os.name != "nt":
        return False
    drive = os.path.splitdrive(os.path.abspath(path))[0] + "\\"
    return ctypes.windll.kernel32.GetDriveTypeW(drive) == 2


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    path = os.path.abspath(sys.argv[1])
    if "onedrive" in path.lower() or not removable(path):
        sys.exit("Refused: the secret key goes only to a USB stick (not to this computer, not to OneDrive).")
    if os.path.exists(path):
        sys.exit("Refused: that file already exists, nothing is overwritten.")
    print("=" * 70)
    print("  THE KEY FILE WILL BE LOCKED WITH A PASSWORD.")
    print("  WRITE THE PASSWORD ON PAPER FIRST. Without it no update can ever be signed again,")
    print("  and the key cannot be recovered. Never send the key file or the password to anyone.")
    print("=" * 70)
    if input("Type exactly '%s' to go on: " % PHRASE).strip() != PHRASE:
        sys.exit("Stopped: nothing was made.")
    password = getpass.getpass("Password (12 characters or more): ")
    if len(password) < 12 or password != getpass.getpass("Again: "):
        sys.exit("Stopped: too short or not the same. Nothing was made.")
    key = Ed25519PrivateKey.generate()
    pem = key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                            serialization.BestAvailableEncryption(password.encode("utf-8")))
    with open(path, "xb") as f:  # exclusive: never over a file that is there
        f.write(pem)
    raw = key.public_key().public_bytes(serialization.Encoding.Raw, serialization.PublicFormat.Raw)
    line = base64.b64encode(raw).decode("ascii")
    with open(KEY_FILE, "w", newline="\n") as f:
        f.write("# The public key that updates of UPhone must be signed by (Ed25519, the raw 32 bytes in base64, one line).\n" + line + "\n")
    print("Secret key written to", path)
    print("Public key (already put in update_key.txt; rebuild the mod):", line)


if __name__ == "__main__":
    main()
