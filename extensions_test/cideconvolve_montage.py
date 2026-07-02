from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
import tifffile
import zarr
from PIL import Image, ImageDraw, ImageFont


def as_czyx(array: np.ndarray, axes: str | None = None) -> np.ndarray:
    array = np.asarray(array)
    if axes:
        axes = axes.upper()
        while "T" in axes:
            t_axis = axes.index("T")
            array = np.take(array, 0, axis=t_axis)
            axes = axes[:t_axis] + axes[t_axis + 1 :]
        if "C" not in axes:
            array = np.expand_dims(array, 0)
            axes = "C" + axes
        if "Z" not in axes:
            c_axis = axes.index("C")
            insert_axis = c_axis + 1
            array = np.expand_dims(array, insert_axis)
            axes = axes[:insert_axis] + "Z" + axes[insert_axis:]
        wanted = "CZYX"
        if all(axis in axes for axis in wanted):
            order = [axes.index(axis) for axis in wanted]
            return np.transpose(array, order)

    if array.ndim == 5:
        return as_czyx(array[0])
    if array.ndim == 4:
        return array
    if array.ndim == 3:
        # Most projected multi-channel outputs are CYX.
        return array[:, np.newaxis, ...]
    if array.ndim == 2:
        return array[np.newaxis, np.newaxis, ...]
    raise ValueError(f"Unsupported image shape: {array.shape}")


def read_ome_tiff(path: Path) -> np.ndarray:
    with tifffile.TiffFile(path) as tif:
        series = tif.series[0]
        return as_czyx(series.asarray(), series.axes)


def read_ome_zarr(path: Path) -> np.ndarray:
    group = zarr.open_group(str(path), mode="r")
    if "0" not in group:
        raise ValueError(f"OME-Zarr level 0 not found: {path}")
    return as_czyx(np.asarray(group["0"]))


def mip(array: np.ndarray, channel: int) -> np.ndarray:
    channel = min(channel, array.shape[0] - 1)
    return np.max(array[channel], axis=0)


def normalize_uint8(image: np.ndarray) -> np.ndarray:
    image = image.astype(np.float32, copy=False)
    lo, hi = np.percentile(image, (0.5, 99.8))
    if hi <= lo:
        lo, hi = float(np.min(image)), float(np.max(image))
    if hi <= lo:
        hi = lo + 1.0
    image = np.clip((image - lo) / (hi - lo), 0, 1)
    return (image * 255).astype(np.uint8)


def rgb_from_channels(array: np.ndarray) -> Image.Image:
    red = normalize_uint8(mip(array, 0))
    if array.shape[0] > 1:
        green = normalize_uint8(mip(array, 1))
    else:
        green = np.zeros_like(red)
    rgb = np.zeros((*red.shape, 3), dtype=np.uint8)
    rgb[..., 0] = red
    rgb[..., 1] = green
    return Image.fromarray(rgb)


def panel(title: str, image: Image.Image, size: tuple[int, int]) -> Image.Image:
    header_h = 34
    panel_img = Image.new("RGB", (size[0], size[1] + header_h), "white")
    draw = ImageDraw.Draw(panel_img)
    draw.rectangle((0, 0, size[0] - 1, size[1] + header_h - 1), outline=(170, 170, 170))
    try:
        font = ImageFont.truetype("arial.ttf", 14)
    except OSError:
        font = ImageFont.load_default()
    draw.text((10, 9), title, fill="black", font=font)
    panel_img.paste(image.resize(size, Image.Resampling.BILINEAR), (0, header_h))
    return panel_img


def stats(label: str, array: np.ndarray) -> str:
    return (
        f"{label}: shape={tuple(array.shape)} "
        f"min={float(np.min(array)):.1f} max={float(np.max(array)):.1f}"
    )


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", required=True, type=Path)
    parser.add_argument("--ome-tiff", required=True, type=Path)
    parser.add_argument("--ome-zarr", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()

    original = read_ome_tiff(args.input)
    ome_tiff = read_ome_tiff(args.ome_tiff)
    ome_zarr = read_ome_zarr(args.ome_zarr)

    print(stats("Input", original))
    print(stats("OME-TIFF output", ome_tiff))
    print(stats("OME-Zarr output", ome_zarr))

    panel_size = (420, 430)
    panels = [
        panel("Input max projection", rgb_from_channels(original), panel_size),
        panel("Deconvolved OME-TIFF", rgb_from_channels(ome_tiff), panel_size),
        panel("Deconvolved OME-Zarr", rgb_from_channels(ome_zarr), panel_size),
    ]

    gap = 16
    title_h = 44
    width = gap + len(panels) * panel_size[0] + (len(panels) - 1) * gap + gap
    height = title_h + panel_size[1] + 34 + gap
    montage = Image.new("RGB", (width, height), "white")
    draw = ImageDraw.Draw(montage)
    try:
        title_font = ImageFont.truetype("arial.ttf", 24)
    except OSError:
        title_font = ImageFont.load_default()
    draw.text((gap, 10), "CI-Deconvolve extension smoke test", fill="black", font=title_font)

    x = gap
    y = title_h
    for panel_img in panels:
        montage.paste(panel_img, (x, y))
        x += panel_size[0] + gap

    args.output.parent.mkdir(parents=True, exist_ok=True)
    montage.save(args.output)
    print(f"Montage: {args.output}")


if __name__ == "__main__":
    main()
