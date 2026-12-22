"""The icons of the two Telegram buttons in Settings: a paper plane (channel) and a speech bubble (author)."""
from pathlib import Path
from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/uphone/textures/gui"
S, BIG = 64, 512


def save(name, paint):
    img = Image.new("RGBA", (BIG, BIG), (0, 0, 0, 0))
    paint(ImageDraw.Draw(img))
    img.resize((S, S), Image.LANCZOS).save(OUT / name)


def plane(d):
    d.polygon([(16, 232), (496, 40), (400, 468), (262, 368), (190, 438), (184, 318)], fill=(42, 171, 238, 255))
    d.polygon([(184, 318), (412, 150), (262, 368), (190, 438)], fill=(178, 222, 247, 255))


def bubble(d):
    d.ellipse([28, 48, 484, 424], fill=(52, 199, 89, 255))
    d.polygon([(92, 320), (52, 488), (224, 408)], fill=(52, 199, 89, 255))
    for x in (156, 256, 356):
        d.ellipse([x - 32, 204, x + 32, 268], fill=(255, 255, 255, 255))


save("link_channel.png", plane)
save("link_author.png", bubble)
