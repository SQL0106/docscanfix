#!/usr/bin/env python3
"""Reusable image/PDF archive helpers.

Existing canonical pipeline for this repo; check `IMAGE_PDF_PLAYBOOK.md`
before writing another script or one-off snippet.

Subcommands:
  inspect    Show size/mode/mtime for image files (or dirs of images)
  crop       Adaptive/fixed edge crop (optional auto top black-band detection)
  rotate     Rotate one image without changing canvas size (white fill)
  clean      White-balance + background flatten, color-safe by default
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
    import numpy as np
    from PIL import Image, ImageFilter
except ImportError as exc:  # pragma: no cover
    raise SystemExit(f"PIL and numpy are required: {exc}")

IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".tif", ".tiff", ".webp", ".bmp"}


def save_image(im: Image.Image, dst: Path, quality: int = 95) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    if dst.suffix.lower() in {".jpg", ".jpeg"}:
        im.save(dst, quality=quality, subsampling=0)
    else:
        im.save(dst)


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


def cmd_crop(args: argparse.Namespace) -> int:
    src = Path(args.src).expanduser()
    dst = Path(args.dst).expanduser()
    with Image.open(src) as im:
        im = im.convert("RGB")
        w, h = im.size
        if min(args.left, args.right, args.top, args.bottom) < 0:
            raise SystemExit("trim values must be >= 0")
        x1, x2, y2 = args.left, w - args.right, h - args.bottom
        if x1 >= x2 or y2 <= args.top:
            raise SystemExit(f"invalid crop: image={w}x{h} args={args}")
        top = args.top
        if args.auto_top:
            gray = im.convert("L")
            max_top = min(args.max_top, y2)
            while top < max_top:
                band = gray.crop((x1, top, x2, min(top + args.band, y2)))
                if min(band.getdata()) >= args.threshold:
                    break
                top += 1
        box = (x1, top, x2, y2)
        out = im.crop(box)
    save_image(out, dst, args.quality)
    print(f"crop {src.name} box={box} -> {dst} size={out.size}")
    return 0


def cmd_rotate(args: argparse.Namespace) -> int:
    src = Path(args.src).expanduser()
    dst = Path(args.dst).expanduser()
    with Image.open(src) as im:
        fixed = im.convert("RGB").rotate(
            args.angle, resample=Image.BICUBIC, fillcolor=(255, 255, 255)
        )
    save_image(fixed, dst, args.quality)
    print(
        f"rotated {src.name} by {args.angle}deg (PIL: positive=CCW) "
        f"-> {dst} size={fixed.size}"
    )
    return 0


def cmd_clean(args: argparse.Namespace) -> int:
    src = Path(args.src).expanduser()
    dst = Path(args.dst).expanduser()
    with Image.open(src) as im:
        orig = im.convert("RGB")
    arr = np.asarray(orig, dtype=np.float32)

    # 1) per-channel paper white balance (bright/paper candidates)
    lum = arr.mean(axis=2)
    paper = lum > np.percentile(lum, 70)
    if not paper.any():
        paper = np.ones_like(lum, dtype=bool)
    white = np.percentile(arr[paper], args.wb_percentile, axis=0)
    arr = np.clip(arr * (255.0 / np.maximum(white, 1.0)), 0, 255)
    balanced = Image.fromarray(arr.astype(np.uint8))

    # 2) flatten background, protect black floor
    gray = balanced.convert("L")
    w, h = gray.size
    small = gray.resize((max(1, w // 8), max(1, h // 8)), Image.BILINEAR)
    bg_small = small.filter(ImageFilter.GaussianBlur(args.bg_blur))
    bg = np.asarray(bg_small.resize((w, h), Image.BILINEAR), dtype=np.float32)
    bg = np.maximum(bg, args.black_floor)
    out = np.clip(np.asarray(gray, dtype=np.float32) * (248.0 / bg), 0, 255)
    result = Image.fromarray(out.astype(np.uint8)).convert("RGB")

    # 3) protect colored regions (photos/stamps/logos): use original pixels
    protected_px = 0
    if args.protect_color:
        delta = arr.max(axis=2) - arr.min(axis=2)
        mask_arr = (delta > args.color_delta).astype(np.uint8) * 255
        protected_px = int((mask_arr > 0).sum())
        mask = Image.fromarray(mask_arr, mode="L")
        if args.feather > 0:
            mask = mask.filter(ImageFilter.GaussianBlur(args.feather))
        result = Image.composite(orig, result, mask)

    save_image(result, dst, args.quality)
    print(
        f"clean {src.name} -> {dst} size={result.size} "
        f"protect_color={args.protect_color} protected_px={protected_px}"
    )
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

    p = sub.add_parser("crop", help="trim edges; optional per-page auto top black-band detection")
    p.add_argument("src")
    p.add_argument("dst")
    p.add_argument("--left", type=int, default=0, help="trim from left (px)")
    p.add_argument("--right", type=int, default=0, help="trim from right (px)")
    p.add_argument("--bottom", type=int, default=0, help="trim from bottom (px)")
    p.add_argument("--top", type=int, default=0, help="starting top trim (px), before auto-top")
    p.add_argument("--auto-top", action="store_true", help="advance top while band has dark pixels")
    p.add_argument("--threshold", type=int, default=200)
    p.add_argument("--band", type=int, default=6)
    p.add_argument("--max-top", type=int, default=120, help="upper bound for auto top trim")
    p.add_argument("--quality", type=int, default=95)
    p.set_defaults(func=cmd_crop)

    p = sub.add_parser("rotate", help="rotate one image, preserve canvas size (PIL: positive=CCW)")
    p.add_argument("src")
    p.add_argument("dst")
    p.add_argument("--angle", type=float, required=True)
    p.add_argument("--quality", type=int, default=95)
    p.set_defaults(func=cmd_rotate)

    p = sub.add_parser("clean", help="white balance + background flatten; colors protected by default")
    p.add_argument("src")
    p.add_argument("dst")
    p.add_argument("--wb-percentile", type=float, default=95.0)
    p.add_argument("--bg-blur", type=float, default=20.0)
    p.add_argument("--black-floor", type=float, default=80.0)
    p.add_argument("--protect-color", action=argparse.BooleanOptionalAction, default=True)
    p.add_argument("--color-delta", type=int, default=30, help="max-min RGB above this = protected")
    p.add_argument("--feather", type=float, default=15.0)
    p.add_argument("--quality", type=int, default=95)
    p.set_defaults(func=cmd_clean)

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
