#!/usr/bin/env python3
"""Reusable image/PDF archive helpers.

Existing canonical pipeline for this repo; check `IMAGE_PDF_PLAYBOOK.md`
before writing another script or one-off snippet.

Subcommands:
  inspect    Show size/mode/mtime for image files (or dirs of images)
  rotate     Rotate one image without changing canvas size (white fill)
  build-pdf  Rebuild a PDF from an ordered page list (PIL, LANCZOS, 300dpi default)
  verify-pdf Check page count / MediaBox / size / sha256 of a PDF
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import sys
from pathlib import Path

try:
    from PIL import Image
except ImportError as exc:  # pragma: no cover
    raise SystemExit(f"PIL is required: {exc}")

IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".tif", ".tiff", ".webp", ".bmp"}


def iter_inputs(raw_paths: list[str]):
    for raw in raw_paths:
        p = Path(raw).expanduser()
        if p.is_dir():
            for child in sorted(p.iterdir()):
                if child.is_file() and child.suffix.lower() in IMAGE_EXTS:
                    yield child
        else:
            yield p


def cmd_inspect(args: argparse.Namespace) -> int:
    rc = 0
    for p in iter_inputs(args.paths):
        try:
            st = p.stat()
            with Image.open(p) as im:
                print(f"{p}\t{im.size[0]}x{im.size[1]}\t{im.mode}\t{st.st_size}B\tmtime={int(st.st_mtime)}")
        except Exception as exc:
            print(f"{p}\tERROR\t{exc}", file=sys.stderr)
            rc = 1
    return rc


def cmd_rotate(args: argparse.Namespace) -> int:
    src = Path(args.src).expanduser()
    dst = Path(args.dst).expanduser()
    dst.parent.mkdir(parents=True, exist_ok=True)
    with Image.open(src) as im:
        fixed = im.convert("RGB").rotate(
            args.angle, resample=Image.BICUBIC, fillcolor=(255, 255, 255)
        )
    if dst.suffix.lower() in {".jpg", ".jpeg"}:
        fixed.save(dst, quality=args.quality, subsampling=0)
    else:
        fixed.save(dst)
    print(f"rotated {src.name} by {args.angle}deg -> {dst} size={fixed.size}")
    return 0


def cmd_build_pdf(args: argparse.Namespace) -> int:
    if args.width <= 0 or args.height <= 0:
        raise SystemExit("width/height must be positive")
    srcs = list(iter_inputs(args.sources))
    if args.from_list:
        for line in Path(args.from_list).expanduser().read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if line and not line.startswith("#"):
                srcs.append(Path(line).expanduser())
    if not srcs:
        raise SystemExit("no source images given")
    target = (args.width, args.height)
    target_ratio = args.width / args.height
    pages = []
    for src in srcs:
        with Image.open(src) as im:
            im = im.convert("RGB")
            ratio = im.size[0] / im.size[1]
            if abs(ratio - target_ratio) / target_ratio > 0.01:
                print(
                    f"WARN aspect ratio mismatch: {src.name} {im.size[0]}x{im.size[1]} "
                    f"({ratio:.4f}) vs target ({target_ratio:.4f})",
                    file=sys.stderr,
                )
                if not args.allow_ratio_mismatch:
                    raise SystemExit(
                        "aborting on aspect mismatch; fix page set or pass --allow-ratio-mismatch"
                    )
            if im.size != target:
                im = im.resize(target, Image.LANCZOS)
            pages.append(im)
    out = Path(args.out).expanduser()
    out.parent.mkdir(parents=True, exist_ok=True)
    pages[0].save(
        out,
        save_all=True,
        append_images=pages[1:],
        resolution=float(args.dpi),
    )
    st = out.stat()
    print(f"wrote {out} pages={len(pages)} size={target[0]}x{target[1]} dpi={args.dpi} bytes={st.st_size}")
    return 0


def cmd_verify_pdf(args: argparse.Namespace) -> int:
    p = Path(args.pdf).expanduser()
    data = p.read_bytes()
    boxes = re.findall(rb"/MediaBox\s*\[([^\]]+)\]", data)
    sizes = sorted({b.decode("utf-8", "replace").strip() for b in boxes})
    st = p.stat()
    sha = hashlib.sha256(data).hexdigest()
    print(f"file={p}")
    print(f"pages={len(boxes)}")
    print(f"mediabox_sizes={sizes}")
    print(f"bytes={st.st_size} mtime={int(st.st_mtime)}")
    print(f"sha256={sha}")
    rc = 0
    if args.pages is not None and len(boxes) != args.pages:
        print(f"ERROR expected pages={args.pages} got {len(boxes)}", file=sys.stderr)
        rc = 1
    if args.unique_size and len(sizes) > 1:
        print("ERROR multiple MediaBox sizes found", file=sys.stderr)
        rc = 1
    return rc


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)

    p = sub.add_parser("inspect", help="show image dimensions/mode/size/mtime")
    p.add_argument("paths", nargs="+")
    p.set_defaults(func=cmd_inspect)

    p = sub.add_parser("rotate", help="rotate one image, preserve canvas size")
    p.add_argument("src")
    p.add_argument("dst")
    p.add_argument("--angle", type=float, required=True)
    p.add_argument("--quality", type=int, default=95)
    p.set_defaults(func=cmd_rotate)

    p = sub.add_parser("build-pdf", help="build PDF from ordered image list")
    p.add_argument("out")
    p.add_argument("sources", nargs="*")
    p.add_argument("--from-list", help="text file with one image path per line (# comments allowed)")
    p.add_argument("--width", type=int, default=2480)
    p.add_argument("--height", type=int, default=3428)
    p.add_argument("--dpi", type=float, default=300.0)
    p.add_argument("--allow-ratio-mismatch", action="store_true")
    p.set_defaults(func=cmd_build_pdf)

    p = sub.add_parser("verify-pdf", help="verify page count/MediaBox/bytes/sha256")
    p.add_argument("pdf")
    p.add_argument("--pages", type=int, default=None)
    p.add_argument("--unique-size", action="store_true", help="fail if page sizes differ")
    p.set_defaults(func=cmd_verify_pdf)

    args = ap.parse_args()
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())
