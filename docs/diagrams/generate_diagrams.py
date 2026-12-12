#!/usr/bin/env python3
"""Генератор графических материалов для курсовой работы «Театральная касса» (theater-mobile).

Стиль и нотация ориентированы на пояснительную записку Волкова М. С.
(«ПЗ Волков ПИн-123 android.pdf», стр. PDF 17 и 49–51, рисунки 1 и Б.1–Б.3):
  - строгий чёрно-белый / монохромный академический стиль для вставки на лист A4 по ГОСТ;
  - отсутствие декоративных презентационных шапок, цветовых плашек и встроенных номеров рисунков;
  - основной комплект для А4 (4 рисунка в docs/diagrams/):
      1. architecture  — архитектура автономного приложения (Compose, ViewModel, SQLite);
      2. use-cases     — UML-диаграмма вариантов использования (Гость, Зритель, Кассир, Администратор);
      3. chen-er       — концептуальная модель данных в нотации Чена с кратностями;
      4. er-sqlite-v5  — физическая ER-модель SQLite v5 в нотации Crow's Foot;
  - комплект для слайдов 16:9 (4 горизонтальных рисунка в docs/diagrams/slides/):
      slide-architecture, slide-use-cases, slide-chen-er, slide-er-sqlite-v5;
  - дополнительные материалы (3 блок-схемы ГОСТ 19.701-90):
      flow-purchase, flow-ticket, flow-schedule.

Все схемы проверены по фактическому исходному коду:
  app/src/main/java/ru/volgin/kassa/ (все 22 файла Kotlin), build.gradle.kts, AndroidManifest.xml.

Запуск (раздельная генерация без перезаписи других комплектов):
  python3 generate_diagrams.py --set main --png             # 4 основных рисунка для А4
  python3 generate_diagrams.py --set slides --png           # 4 горизонтальных рисунка для слайдов 16:9
  python3 generate_diagrams.py --set main-and-slides --png  # основные А4 + слайды 16:9 (без flow-*)
  python3 generate_diagrams.py --set extra --png            # только дополнительные блок-схемы (3 рисунка)
  python3 generate_diagrams.py --only architecture          # выборочная пересборка
  python3 generate_diagrams.py --set all --png              # все схемы
"""

from __future__ import annotations

import argparse
import html
import subprocess
import sys
from pathlib import Path
from typing import Iterable, Sequence

from PIL import ImageFont

OUT_DIR = Path(__file__).resolve().parent

FONT_SANS = "Liberation Sans, Arial, Helvetica, sans-serif"
FONT_MONO = "Liberation Mono, Consolas, monospace"

FONT_PATHS = {
    ("sans", False): "/usr/share/fonts/liberation-sans-fonts/LiberationSans-Regular.ttf",
    ("sans", True): "/usr/share/fonts/liberation-sans-fonts/LiberationSans-Bold.ttf",
    ("mono", False): "/usr/share/fonts/liberation-mono-fonts/LiberationMono-Regular.ttf",
    ("mono", True): "/usr/share/fonts/liberation-mono-fonts/LiberationMono-Bold.ttf",
}

# Монохромная инженерная палитра (как в ПЗ Волкова: Рисунок 1, Б.1–Б.3)
INK = "#111111"        # основной текст и акценты
STROKE = "#222222"     # контуры блоков, таблиц, ромбов
LINE = "#2A2A2A"       # ортогональные связи и стрелки
MUTED = "#4F4F4F"      # типы данных, пояснения, второстепенные подписи
SUBTLE = "#6B6B6B"     # рамки групп, тонкие разделители
DIVIDER = "#BFBFBF"    # внутренние разделители в таблицах
BG = "#FFFFFF"         # чистый белый лист
HDR_BG = "#EFEFEF"     # заголовок таблицы / полосы (как на Рис. Б.3)
ZONE_BG = "#FAFAFA"    # едва заметная подложка пунктирной зоны транзакции
SOFT_BG = "#F5F5F5"    # мягкая заливка для акцента конечных/итоговых блоков

_FONT_CACHE: dict[tuple[str, bool, int], ImageFont.FreeTypeFont] = {}
WARNINGS: list[str] = []


def esc(text: str) -> str:
    return html.escape(text, quote=True)


def measure(text: str, size: float, bold: bool = False, mono: bool = False) -> float:
    """Точная ширина строки в пикселях по метрикам установленного Liberation Sans/Mono."""
    family = "mono" if mono else "sans"
    key = (family, bold, round(size * 10))
    font = _FONT_CACHE.get(key)
    if font is None:
        font = ImageFont.truetype(FONT_PATHS[(family, bold)], size=size)
        _FONT_CACHE[key] = font
    bbox = font.getbbox(text)
    return float(bbox[2] - bbox[0])


def check_fit(text: str, max_w: float, size: float, ctx: str, bold: bool = False, mono: bool = False) -> None:
    w = measure(text, size, bold=bold, mono=mono)
    if w > max_w:
        WARNINGS.append(f"[{ctx}] переполнение текста ({w:.1f}px > {max_w:.1f}px): {text!r}")


class SvgCanvas:
    def __init__(self, width: int, height: int, title: str) -> None:
        self.width = width
        self.height = height
        self.title = title
        self.defs: list[str] = []
        self.elements: list[str] = []

    def add_def(self, snippet: str) -> None:
        self.defs.append(snippet)

    def add(self, snippet: str) -> None:
        self.elements.append(snippet)

    def rect(
        self,
        x: float,
        y: float,
        w: float,
        h: float,
        *,
        fill: str = BG,
        stroke: str = STROKE,
        sw: float = 1.25,
        rx: float = 0.0,
        dash: str | None = None,
    ) -> None:
        d = f' stroke-dasharray="{dash}"' if dash else ""
        r = f' rx="{rx:.1f}" ry="{rx:.1f}"' if rx > 0 else ""
        self.add(
            f'<rect x="{x:.1f}" y="{y:.1f}" width="{w:.1f}" height="{h:.1f}"'
            f'{r} fill="{fill}" stroke="{stroke}" stroke-width="{sw:.2f}"{d}/>'
        )

    def line(
        self,
        x1: float,
        y1: float,
        x2: float,
        y2: float,
        *,
        stroke: str = LINE,
        sw: float = 1.15,
        dash: str | None = None,
    ) -> None:
        d = f' stroke-dasharray="{dash}"' if dash else ""
        self.add(
            f'<line x1="{x1:.1f}" y1="{y1:.1f}" x2="{x2:.1f}" y2="{y2:.1f}"'
            f' stroke="{stroke}" stroke-width="{sw:.2f}"{d}/>'
        )

    def polyline(
        self,
        pts: Sequence[tuple[float, float]],
        *,
        stroke: str = LINE,
        sw: float = 1.15,
        dash: str | None = None,
    ) -> None:
        p = " ".join(f"{x:.1f},{y:.1f}" for x, y in pts)
        d = f' stroke-dasharray="{dash}"' if dash else ""
        self.add(
            f'<polyline points="{p}" fill="none" stroke="{stroke}"'
            f' stroke-width="{sw:.2f}" stroke-linejoin="miter"{d}/>'
        )

    def arrow_head(self, x: float, y: float, direction: str, size: float = 7.5, fill: str = LINE) -> None:
        """Явный векторный наконечник стрелки (одинаков в Inkscape, Word, браузерах и rsvg)."""
        hs = size * 0.48
        if direction == "down":
            pts = [(x, y), (x - hs, y - size), (x + hs, y - size)]
        elif direction == "up":
            pts = [(x, y), (x - hs, y + size), (x + hs, y + size)]
        elif direction == "right":
            pts = [(x, y), (x - size, y - hs), (x - size, y + hs)]
        elif direction == "left":
            pts = [(x, y), (x + size, y - hs), (x + size, y + hs)]
        else:
            raise ValueError(f"Unknown direction: {direction}")
        p = " ".join(f"{px:.1f},{py:.1f}" for px, py in pts)
        self.add(f'<polygon points="{p}" fill="{fill}"/>')

    def arrow(
        self,
        pts: Sequence[tuple[float, float]],
        *,
        stroke: str = LINE,
        sw: float = 1.15,
        dash: str | None = None,
        head: bool = True,
        head_size: float = 7.5,
    ) -> None:
        assert len(pts) >= 2
        x1, y1 = pts[-2]
        x2, y2 = pts[-1]
        if abs(x2 - x1) >= abs(y2 - y1):
            direction = "right" if x2 > x1 else "left"
        else:
            direction = "down" if y2 > y1 else "up"

        adj = list(pts)
        if head:
            trim = head_size * 0.40
            if direction == "down":
                adj[-1] = (x2, y2 - trim)
            elif direction == "up":
                adj[-1] = (x2, y2 + trim)
            elif direction == "right":
                adj[-1] = (x2 - trim, y2)
            elif direction == "left":
                adj[-1] = (x2 + trim, y2)

        self.polyline(adj, stroke=stroke, sw=sw, dash=dash)
        if head:
            self.arrow_head(x2, y2, direction, size=head_size, fill=stroke)

    def text(
        self,
        x: float,
        y: float,
        content: str,
        *,
        size: float = 11.5,
        bold: bool = False,
        italic: bool = False,
        mono: bool = False,
        fill: str = INK,
        anchor: str = "start",
    ) -> None:
        fam = FONT_MONO if mono else FONT_SANS
        w = "700" if bold else "400"
        st = ' font-style="italic"' if italic else ""
        self.add(
            f'<text x="{x:.1f}" y="{y:.1f}" text-anchor="{anchor}" font-family="{fam}"'
            f' font-size="{size:.1f}" font-weight="{w}"{st} fill="{fill}">{esc(content)}</text>'
        )

    def text_lines(
        self,
        cx: float,
        cy: float,
        lines: Sequence[tuple[str, float, bool, str]],
        *,
        line_gap: float = 4.0,
        max_w: float | None = None,
        ctx: str = "",
    ) -> None:
        heights = [sz for _, sz, _, _ in lines]
        total_h = sum(heights) + line_gap * max(0, len(lines) - 1)
        cur_y = cy - total_h / 2.0
        for txt, sz, bold, fill in lines:
            if max_w is not None:
                check_fit(txt, max_w, sz, ctx, bold=bold)
            baseline = cur_y + sz * 0.80
            self.text(cx, baseline, txt, size=sz, bold=bold, fill=fill, anchor="middle")
            cur_y += sz + line_gap

    def terminator(
        self,
        cx: float,
        y: float,
        w: float,
        h: float,
        lines: Sequence[tuple[str, float, bool, str]],
        *,
        fill: str = SOFT_BG,
        ctx: str = "terminator",
    ) -> None:
        """ГОСТ 19.701-90: Терминатор (Начало / Конец)."""
        self.rect(cx - w / 2, y, w, h, fill=fill, stroke=STROKE, sw=1.35, rx=h / 2.0)
        self.text_lines(cx, y + h / 2, lines, line_gap=3.5, max_w=w - h * 0.7, ctx=ctx)

    def process(
        self,
        x: float,
        y: float,
        w: float,
        h: float,
        lines: Sequence[tuple[str, float, bool, str]],
        *,
        fill: str = BG,
        sw: float = 1.25,
        dash: str | None = None,
        ctx: str = "process",
    ) -> None:
        """ГОСТ 19.701-90: Процесс (действие / операция)."""
        self.rect(x, y, w, h, fill=fill, stroke=STROKE, sw=sw, rx=0.0, dash=dash)
        self.text_lines(x + w / 2, y + h / 2, lines, line_gap=3.5, max_w=w - 18, ctx=ctx)

    def predefined_process(
        self,
        x: float,
        y: float,
        w: float,
        h: float,
        lines: Sequence[tuple[str, float, bool, str]],
        *,
        fill: str = BG,
        ctx: str = "predefined",
    ) -> None:
        """ГОСТ 19.701-90: Предопределённый процесс (вызов подпрограммы)."""
        self.rect(x, y, w, h, fill=fill, stroke=STROKE, sw=1.25, rx=0.0)
        inset = 10.0
        self.line(x + inset, y, x + inset, y + h, stroke=STROKE, sw=1.15)
        self.line(x + w - inset, y, x + w - inset, y + h, stroke=STROKE, sw=1.15)
        self.text_lines(x + w / 2, y + h / 2, lines, line_gap=3.5, max_w=w - 34, ctx=ctx)

    def decision(
        self,
        cx: float,
        y: float,
        w: float,
        h: float,
        lines: Sequence[tuple[str, float, bool, str]],
        *,
        fill: str = BG,
        ctx: str = "decision",
    ) -> None:
        """ГОСТ 19.701-90: Решение (ромб ветвления)."""
        cy = y + h / 2.0
        pts = [(cx, y), (cx + w / 2, cy), (cx, y + h), (cx - w / 2, cy)]
        p = " ".join(f"{px:.1f},{py:.1f}" for px, py in pts)
        self.add(
            f'<polygon points="{p}" fill="{fill}" stroke="{STROKE}"'
            f' stroke-width="1.25" stroke-linejoin="miter"/>'
        )
        heights = [sz for _, sz, _, _ in lines]
        gap = 3.0
        total_h = sum(heights) + gap * max(0, len(lines) - 1)
        cur_y = cy - total_h / 2.0
        for txt, sz, bold, color in lines:
            row_mid = cur_y + sz / 2.0
            dy_top = abs((row_mid - sz * 0.45) - cy)
            dy_bot = abs((row_mid + sz * 0.45) - cy)
            dy = max(dy_top, dy_bot)
            avail = max(20.0, w * (1.0 - 2.0 * dy / h) - 14.0)
            check_fit(txt, avail, sz, ctx, bold=bold)
            self.text(cx, cur_y + sz * 0.80, txt, size=sz, bold=bold, fill=color, anchor="middle")
            cur_y += sz + gap

    def zone(
        self,
        x: float,
        y: float,
        w: float,
        h: float,
        label: str,
        *,
        fill: str = ZONE_BG,
        label_align: str = "left",
        label_x: float | None = None,
        ctx: str = "zone",
    ) -> None:
        """Пунктирная рамка логической группы / транзакции.
        label_align / label_x позволяют размещать заголовок в стороне от входящих стрелок.
        """
        self.rect(x, y, w, h, fill=fill, stroke=SUBTLE, sw=1.1, rx=2.0, dash="6 4")
        lw = measure(label, 11.0, bold=True) + 14.0
        check_fit(label, w - 28, 11.0, ctx, bold=True)
        if label_x is not None:
            bx = label_x
        elif label_align == "right":
            bx = x + w - lw - 14.0
        else:
            bx = x + 12.0
        self.rect(bx, y - 9, lw, 18, fill=BG, stroke="none", sw=0)
        self.text(bx + 7, y + 4.0, label, size=11.0, bold=True, fill=INK, anchor="start")

    def edge_label(
        self,
        x: float,
        y: float,
        text: str,
        *,
        anchor: str = "middle",
        bold: bool = True,
        size: float = 10.5,
        bg_pad: float = 3.0,
    ) -> None:
        w = measure(text, size, bold=bold)
        rx = x - w / 2 - bg_pad if anchor == "middle" else (x - bg_pad if anchor == "start" else x - w - bg_pad)
        self.rect(rx, y - size + 1.0, w + 2 * bg_pad, size + 3.5, fill=BG, stroke="none", sw=0)
        self.text(x, y, text, size=size, bold=bold, fill=INK, anchor=anchor)

    def crows_foot_end(
        self,
        x: float,
        y: float,
        into_side: str,
        kind: str,
        *,
        sw: float = 1.25,
        scale: float = 1.0,
    ) -> None:
        """Окончание связи в нотации Crow's Foot (как на Рисунке Б.3 ПЗ Волкова)."""
        vec = {
            "left": (-1.0, 0.0),
            "right": (1.0, 0.0),
            "top": (0.0, -1.0),
            "bottom": (0.0, 1.0),
        }[into_side]
        dx, dy = vec
        px, py = -dy, dx

        def pt(dist: float, perp: float = 0.0) -> tuple[float, float]:
            return (x + dx * dist * scale + px * perp * scale, y + dy * dist * scale + py * perp * scale)

        if kind == "1":
            p1, p2 = pt(7.0, -5.5), pt(7.0, 5.5)
            self.line(p1[0], p1[1], p2[0], p2[1], stroke=LINE, sw=sw)
        elif kind == "0..1":
            p1, p2 = pt(6.0, -5.5), pt(6.0, 5.5)
            self.line(p1[0], p1[1], p2[0], p2[1], stroke=LINE, sw=sw)
            cx, cy = pt(13.5, 0.0)
            self.add(
                f'<circle cx="{cx:.1f}" cy="{cy:.1f}" r="{3.8 * scale:.1f}" fill="{BG}" stroke="{LINE}" stroke-width="{sw:.2f}"/>'
            )
        elif kind == "0..N":
            base = pt(10.5, 0.0)
            top_tip = pt(0.5, -5.8)
            bot_tip = pt(0.5, 5.8)
            self.line(base[0], base[1], top_tip[0], top_tip[1], stroke=LINE, sw=sw)
            self.line(base[0], base[1], bot_tip[0], bot_tip[1], stroke=LINE, sw=sw)
            cx, cy = pt(15.5, 0.0)
            self.add(
                f'<circle cx="{cx:.1f}" cy="{cy:.1f}" r="{3.8 * scale:.1f}" fill="{BG}" stroke="{LINE}" stroke-width="{sw:.2f}"/>'
            )
        else:
            raise ValueError(f"Unknown Crow's Foot kind: {kind}")

    def save(self, filename: str) -> Path:
        defs_block = ""
        if self.defs:
            defs_block = "  <defs>\n" + "\n".join(f"    {d}" for d in self.defs) + "\n  </defs>\n"
        body = "\n".join(f"  {el}" for el in self.elements)
        svg_text = (
            '<?xml version="1.0" encoding="UTF-8"?>\n'
            f'<svg xmlns="http://www.w3.org/2000/svg" width="{self.width}" height="{self.height}"'
            f' viewBox="0 0 {self.width} {self.height}">\n'
            f"  <title>{esc(self.title)}</title>\n"
            f"{defs_block}"
            f'  <rect x="0" y="0" width="{self.width}" height="{self.height}" fill="{BG}"/>\n'
            f"{body}\n"
            "</svg>\n"
        )
        path = OUT_DIR / filename
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(svg_text, encoding="utf-8")
        return path

    def ellipse(
        self,
        cx: float,
        cy: float,
        rx: float,
        ry: float,
        *,
        fill: str = BG,
        stroke: str = STROKE,
        sw: float = 1.2,
        dash: str | None = None,
    ) -> None:
        d = f' stroke-dasharray="{dash}"' if dash else ""
        self.add(
            f'<ellipse cx="{cx:.1f}" cy="{cy:.1f}" rx="{rx:.1f}" ry="{ry:.1f}"'
            f' fill="{fill}" stroke="{stroke}" stroke-width="{sw:.2f}"{d}/>'
        )

    def circle(
        self,
        cx: float,
        cy: float,
        r: float,
        *,
        fill: str = BG,
        stroke: str = STROKE,
        sw: float = 1.2,
    ) -> None:
        self.add(
            f'<circle cx="{cx:.1f}" cy="{cy:.1f}" r="{r:.1f}"'
            f' fill="{fill}" stroke="{stroke}" stroke-width="{sw:.2f}"/>'
        )

    def open_arrow_head(
        self,
        x: float,
        y: float,
        angle_deg: float,
        size: float = 8.5,
        stroke: str = LINE,
        sw: float = 1.15,
    ) -> None:
        """Открытый наконечник стрелки (для UML <<include>>/<<extend>>)."""
        import math
        rad = math.radians(angle_deg)
        a1 = rad + math.radians(150)
        a2 = rad - math.radians(150)
        p1 = (x + size * math.cos(a1), y + size * math.sin(a1))
        p2 = (x + size * math.cos(a2), y + size * math.sin(a2))
        self.polyline([p1, (x, y), p2], stroke=stroke, sw=sw)

    def dashed_uml_arrow(
        self,
        x1: float,
        y1: float,
        x2: float,
        y2: float,
        label: str | None = None,
        *,
        label_pos: float = 0.5,
        label_dy: float = 0.0,
        label_dx: float = 0.0,
        dash: str = "5 4",
        sw: float = 1.05,
        size: float = 8.0,
        label_size: float = 9.2,
    ) -> None:
        import math
        self.line(x1, y1, x2, y2, stroke=LINE, sw=sw, dash=dash)
        ang = math.degrees(math.atan2(y2 - y1, x2 - x1))
        self.open_arrow_head(x2, y2, ang, size=size, stroke=LINE, sw=max(1.15, sw))
        if label:
            lx = x1 + (x2 - x1) * label_pos + label_dx
            ly = y1 + (y2 - y1) * label_pos + label_dy
            self.edge_label(lx, ly, label, bold=False, size=label_size, bg_pad=3.0)

    def actor(
        self,
        cx: float,
        top_y: float,
        label: str,
        *,
        scale: float = 1.0,
        sw: float = 1.35,
        label_size: float | None = None,
    ) -> None:
        """UML-актёр (стилизованная фигура человека) как на Рисунке Б.1 ПЗ Волкова."""
        r = 10.5 * scale
        head_cy = top_y + r
        neck_y = head_cy + r
        arm_y = neck_y + 10.0 * scale
        hip_y = neck_y + 27.0 * scale
        foot_y = hip_y + 22.0 * scale
        arm_dx = 17.0 * scale
        leg_dx = 14.0 * scale
        lsz = label_size if label_size is not None else 11.5 * scale

        self.circle(cx, head_cy, r, fill=BG, stroke=STROKE, sw=sw)
        self.line(cx, neck_y, cx, hip_y, stroke=STROKE, sw=sw)
        self.line(cx - arm_dx, arm_y, cx + arm_dx, arm_y, stroke=STROKE, sw=sw)
        self.line(cx, hip_y, cx - leg_dx, foot_y, stroke=STROKE, sw=sw)
        self.line(cx, hip_y, cx + leg_dx, foot_y, stroke=STROKE, sw=sw)
        self.text(cx, foot_y + lsz + 5.0 * scale, label, size=lsz, bold=True, fill=INK, anchor="middle")

    def diamond(
        self,
        cx: float,
        cy: float,
        hw: float,
        hh: float,
        lines: Sequence[tuple[str, float, bool, str]],
        *,
        fill: str = BG,
        sw: float = 1.25,
        ctx: str = "diamond",
    ) -> None:
        """Ромб связи в нотации Чена (как на Рисунке Б.2 ПЗ Волкова)."""
        pts = [(cx, cy - hh), (cx + hw, cy), (cx, cy + hh), (cx - hw, cy)]
        p = " ".join(f"{px:.1f},{py:.1f}" for px, py in pts)
        self.add(
            f'<polygon points="{p}" fill="{fill}" stroke="{STROKE}"'
            f' stroke-width="{sw:.2f}" stroke-linejoin="miter"/>'
        )
        heights = [sz for _, sz, _, _ in lines]
        gap = 2.5
        total_h = sum(heights) + gap * max(0, len(lines) - 1)
        cur_y = cy - total_h / 2.0
        for txt, sz, bold, color in lines:
            row_mid = cur_y + sz / 2.0
            dy = min(hh - 1.0, abs(row_mid - cy) + sz * 0.45)
            avail = max(20.0, 2.0 * hw * (1.0 - dy / hh) - 10.0)
            check_fit(txt, avail, sz, ctx, bold=bold)
            self.text(cx, cur_y + sz * 0.80, txt, size=sz, bold=bold, fill=color, anchor="middle")
            cur_y += sz + gap

    def rich_text_center(
        self,
        cx: float,
        y: float,
        parts: Sequence[tuple[str, bool, bool]],
        *,
        size: float = 10.0,
        fill: str = INK,
        ctx: str = "rich",
        max_w: float | None = None,
    ) -> None:
        """Центрированная строка с поддержкой подчёркнутых (PK) и жирных фрагментов."""
        full = "".join(t for t, _, _ in parts)
        if max_w is not None:
            check_fit(full, max_w, size, ctx, bold=any(b for _, b, _ in parts))
        spans = []
        for txt, bold, underline in parts:
            attrs = []
            if bold:
                attrs.append('font-weight="700"')
            if underline:
                attrs.append('text-decoration="underline"')
            attr_s = (" " + " ".join(attrs)) if attrs else ""
            spans.append(f"<tspan{attr_s}>{esc(txt)}</tspan>")
        self.add(
            f'<text x="{cx:.1f}" y="{y:.1f}" text-anchor="middle" font-family="{FONT_SANS}"'
            f' font-size="{size:.1f}" fill="{fill}">{"".join(spans)}</text>'
        )


# =============================================================================
# 1. Физическая ER-модель SQLite v5 (по образцу Рисунка Б.3 ПЗ Волкова)
# =============================================================================

def build_er_diagram() -> Path:
    W, H = 1090, 1040
    svg = SvgCanvas(W, H, "Физическая модель базы данных SQLite kassa.db (версия 5)")

    HDR_H = 38.0
    ROW_H = 28.0
    PAD_B = 10.0

    # Два столбца таблиц (увеличенный шрифт для А4, средний коридор 116px)
    LX, LW = 56.0, 422.0   # левый столбец: 56..478
    RX, RW = 594.0, 444.0  # правый столбец: 594..1038

    def draw_table(
        x: float,
        y: float,
        w: float,
        name: str,
        columns: Sequence[tuple[str, str, str]],
    ) -> dict[str, object]:
        body_h = len(columns) * ROW_H + PAD_B
        total_h = HDR_H + body_h

        svg.rect(x, y, w, total_h, fill=BG, stroke=STROKE, sw=1.5)
        svg.rect(x, y, w, HDR_H, fill=HDR_BG, stroke=STROKE, sw=1.5)
        check_fit(name, w - 24, 15.0, f"er:{name}", bold=True)
        svg.text(x + w / 2, y + 24.5, name, size=15.0, bold=True, fill=INK, anchor="middle")

        row_centers: dict[str, float] = {}
        for idx, (col, dtype, tags) in enumerate(columns):
            ry = y + HDR_H + idx * ROW_H + 19.5
            row_centers[col] = y + HDR_H + idx * ROW_H + ROW_H / 2.0
            left_x = x + 13.0
            svg.text(left_x, ry, col, size=13.0, bold=True, fill=INK, anchor="start")
            cur_x = left_x + measure(col, 13.0, bold=True) + 4.5
            type_str = f": {dtype}"
            svg.text(cur_x, ry, type_str, size=12.0, bold=False, fill=INK, anchor="start")
            cur_x += measure(type_str, 12.0, bold=False)
            if tags:
                cur_x += 6.0
                svg.text(cur_x, ry, tags, size=11.5, bold=True, fill=INK, anchor="start")
                cur_x += measure(tags, 11.5, bold=True)
            if cur_x > x + w - 10.0:
                WARNINGS.append(
                    f"[er:{name}.{col}] переполнение строки ({cur_x - x:.1f}px > {w - 10.0:.1f}px)"
                )

        return {
            "x": x,
            "y": y,
            "w": w,
            "h": total_h,
            "right": x + w,
            "bottom": y + total_h,
            "rows": row_centers,
        }

    # --- Таблицы по BoxOffice.kt (DB_VERSION = 5) ---
    t_genres = draw_table(
        LX, 26, LW, "genres",
        [
            ("id", "INTEGER", "PK · AI"),
            ("name", "TEXT", "NN · UQ · CHECK(trim > 0)"),
        ],
    )

    t_halls = draw_table(
        RX, 26, RW, "halls",
        [
            ("id", "INTEGER", "PK · AI"),
            ("name", "TEXT", "NN · UQ · CHECK(trim > 0)"),
            ("rows", "INTEGER", "NN · CHECK(1..20)"),
            ("seats_per_row", "INTEGER", "NN · CHECK(1..12)"),
        ],
    )

    t_plays = draw_table(
        LX, 198, LW, "plays",
        [
            ("id", "INTEGER", "PK · AI"),
            ("title", "TEXT", "NN · CHECK(trim > 0)"),
            ("description", "TEXT", "NN"),
            ("genre_id", "INTEGER", "FK · NN"),
            ("duration", "INTEGER", "NN · DEF 120"),
            ("age", "INTEGER", "NN · DEF 0"),
        ],
    )

    t_shows = draw_table(
        RX, 232, RW, "shows",
        [
            ("id", "INTEGER", "PK · AI"),
            ("play_id", "INTEGER", "FK · NN"),
            ("hall_id", "INTEGER", "FK · NN"),
            ("starts_at", "INTEGER", "NN"),
            ("price", "INTEGER", "NN · CHECK(> 0)"),
        ],
    )

    t_users = draw_table(
        LX, 464, LW, "users",
        [
            ("id", "INTEGER", "PK · AI"),
            ("login", "TEXT", "NN · UQ · CHECK(trim > 0)"),
            ("name", "TEXT", "NN · CHECK(trim > 0)"),
            ("role", "TEXT", "NN · CHECK(VIEWER|ADMIN|CASHIER)"),
            ("password_salt", "TEXT", "NN · DEF ''"),
            ("password_hash", "TEXT", "NN · DEF ''"),
        ],
    )

    t_orders = draw_table(
        RX, 464, RW, "orders",
        [
            ("id", "INTEGER", "PK · AI"),
            ("user_id", "INTEGER", "FK · NN"),
            ("show_id", "INTEGER", "FK · NN"),
            ("created_at", "INTEGER", "NN"),
            ("order_role", "TEXT", "NN · DEF 'VIEWER' · CHECK"),
        ],
    )

    t_tickets = draw_table(
        RX, 742, RW, "tickets",
        [
            ("id", "INTEGER", "PK · AI"),
            ("order_id", "INTEGER", "FK · NN"),
            ("show_id", "INTEGER", "FK · NN"),
            ("seat", "INTEGER", "NN · CHECK(> 0)"),
            ("price", "INTEGER", "NN · CHECK(> 0)"),
            ("status", "TEXT", "NN · DEF 'SOLD' · CHECK"),
            ("processed_by", "INTEGER", "FK"),
            ("processed_at", "INTEGER", ""),
        ],
    )

    # --- Ортогональные связи Crow's Foot (7 внешних ключей, 0 пересечений) ---
    def row_y(tbl: dict[str, object], col: str) -> float:
        return float(tbl["rows"][col])  # type: ignore[index]

    esw = 1.45

    # 1. genres.id (1) — (0..N) plays.genre_id (левый коридор x = 22)
    y_g = row_y(t_genres, "id")
    y_pg = row_y(t_plays, "genre_id")
    svg.polyline([(LX, y_g), (22, y_g), (22, y_pg), (LX, y_pg)], sw=esw)
    svg.crows_foot_end(LX, y_g, "left", "1", sw=esw)
    svg.crows_foot_end(LX, y_pg, "left", "0..N", sw=esw)

    # 2. plays.id (1) — (0..N) shows.play_id (средний коридор x = 536)
    y_p = row_y(t_plays, "id")
    y_sp = row_y(t_shows, "play_id")
    svg.polyline([(LX + LW, y_p), (536, y_p), (536, y_sp), (RX, y_sp)], sw=esw)
    svg.crows_foot_end(LX + LW, y_p, "right", "1", sw=esw)
    svg.crows_foot_end(RX, y_sp, "left", "0..N", sw=esw)

    # 3. halls.id (1) — (0..N) shows.hall_id (прямая вертикаль между halls и shows)
    hx = RX + RW / 2.0
    svg.polyline([(hx, float(t_halls["bottom"])), (hx, float(t_shows["y"]))], sw=esw)
    svg.crows_foot_end(hx, float(t_halls["bottom"]), "bottom", "1", sw=esw)
    svg.crows_foot_end(hx, float(t_shows["y"]), "top", "0..N", sw=esw)
    svg.text(hx + 12, (float(t_halls["bottom"]) + float(t_shows["y"])) / 2.0 + 4.0,
             "hall_id", size=11.5, fill=INK, anchor="start")

    # 4. shows.id (1) — (0..N) orders.show_id (правый коридор x = 1068)
    y_s = row_y(t_shows, "id")
    y_os = row_y(t_orders, "show_id")
    svg.polyline([(RX + RW, y_s), (1068, y_s), (1068, y_os), (RX + RW, y_os)], sw=esw)
    svg.crows_foot_end(RX + RW, y_s, "right", "1", sw=esw)
    svg.crows_foot_end(RX + RW, y_os, "right", "0..N", sw=esw)

    # 5. users.id (1) — (0..N) orders.user_id (средний коридор x = 548)
    y_u = row_y(t_users, "id")
    y_ou = row_y(t_orders, "user_id")
    svg.polyline([(LX + LW, y_u - 7), (548, y_u - 7), (548, y_ou), (RX, y_ou)], sw=esw)
    svg.crows_foot_end(LX + LW, y_u - 7, "right", "1", sw=esw)
    svg.crows_foot_end(RX, y_ou, "left", "0..N", sw=esw)

    # 6. users.id (0..1) — (0..N) tickets.processed_by (левая трасса среднего коридора x = 512)
    y_tp = row_y(t_tickets, "processed_by")
    svg.polyline([(LX + LW, y_u + 10), (512, y_u + 10), (512, y_tp), (RX, y_tp)], sw=esw)
    svg.crows_foot_end(LX + LW, y_u + 10, "right", "0..1", sw=esw)
    svg.crows_foot_end(RX, y_tp, "left", "0..N", sw=esw)
    svg.text(518, y_tp - 10, "processed_by", size=10.5, fill=INK, anchor="start")

    # 7. orders.(id, show_id) (1) — (0..N) tickets.(order_id, show_id) (составной FK, ON DELETE CASCADE)
    ox = RX + RW / 2.0
    ob = float(t_orders["bottom"])
    ty = float(t_tickets["y"])
    svg.polyline([(ox, ob), (ox, ty)], sw=esw)
    svg.crows_foot_end(ox, ob, "bottom", "1", sw=esw)
    svg.crows_foot_end(ox, ty, "top", "0..N", sw=esw)
    svg.text(ox + 12, (ob + ty) / 2.0 - 4, "(order_id, show_id)", size=11.5, bold=True, fill=INK, anchor="start")

    return svg.save("er-sqlite-v5.svg")


# =============================================================================
# 2. Блок-схема покупки и продажи билетов (ГОСТ 19.701-90, монохром)
# =============================================================================

def build_purchase_flow() -> Path:
    W, H = 1076, 1446
    svg = SvgCanvas(W, H, "Блок-схема алгоритма покупки и продажи билетов")

    CX = 334.0        # основная вертикальная ось алгоритма
    RX = 616.0        # левая грань столбца откатов и правых веток
    RW = 374.0        # ширина правых блоков (616..990)
    ERR_BUS = 1030.0  # правая вертикальная шина отката -> catch(IllegalArgumentException)

    # 1. Начало
    svg.terminator(
        CX, 26, 468, 46,
        [
            ("Начало: экран «Выбор мест» (Seating)", 12.0, True, INK),
            ("Нажата «Купить» / «Продать» (показ не начался, selected ≠ ∅)", 10.0, False, MUTED),
        ],
        ctx="pur:start",
    )
    svg.arrow([(CX, 72), (CX, 98)])

    # 2. Проверка авторизации
    svg.decision(
        CX, 98, 324, 62,
        [
            ("Пользователь авторизован", 11.0, True, INK),
            ("(user != null)?", 10.5, False, MUTED),
        ],
        ctx="pur:d_auth",
    )
    svg.arrow([(CX + 162, 129), (RX, 129)])
    svg.edge_label(548, 123, "Нет")
    svg.process(
        RX, 96, RW, 66,
        [
            ("Переход на «Кабинет» (Page.PROFILE)", 11.0, True, INK),
            ("show и selected сохраняются; после входа", 10.0, False, MUTED),
            ("VIEWER/CASHIER — возврат на Page.SEATS", 10.0, False, MUTED),
        ],
        ctx="pur:profile",
    )
    # Возвратная пунктирная стрелка после входа на Начало
    svg.arrow([(RX + RW / 2, 96), (RX + RW / 2, 49), (CX + 234, 49)], dash="5 3")
    svg.edge_label(686, 42, "после входа", bold=False, size=9.8)

    svg.arrow([(CX, 160), (CX, 188)])
    svg.edge_label(CX + 20, 177, "Да")

    svg.process(
        CX - 230, 188, 460, 48,
        [
            ("Диалог подтверждения заказа (AlertDialog)", 11.5, True, INK),
            ("спектакль, дата и время МСК, зал, выбранные места, итоговая сумма", 10.0, False, MUTED),
        ],
        ctx="pur:dialog",
    )
    svg.arrow([(CX, 236), (CX, 262)])

    # 3. Подтверждение в диалоге
    svg.decision(
        CX, 262, 290, 56,
        [("Покупка / продажа подтверждена?", 11.0, True, INK)],
        ctx="pur:d_confirm",
    )
    # Стрелка доходит точно до левой грани терминатора (x = RX)
    svg.arrow([(CX + 145, 290), (RX, 290)])
    svg.edge_label(548, 284, "Нет")
    svg.terminator(
        RX + RW / 2, 269, RW, 42,
        [("Отмена, возврат на схему зала (Seating)", 11.0, True, INK)],
        ctx="pur:cancel",
    )

    svg.arrow([(CX, 318), (CX, 344)])
    svg.edge_label(CX + 20, 334, "Да")

    # 4. BookingViewModel.buy()
    svg.predefined_process(
        CX - 246, 344, 492, 48,
        [
            ("Вызов BookingViewModel.buy() на Dispatchers.IO", 11.5, True, INK),
            ("CASHIER → office.sell();  VIEWER → office.purchase() → createOrder()", 10.0, False, MUTED),
        ],
        ctx="pur:vm_buy",
    )

    # === Пунктирная зона транзакции SQLite (подпись справа от входящей стрелки CX=334!) ===
    svg.zone(
        32, 418, 976, 704,
        "Транзакция SQLite: BoxOffice.createOrder() [db.beginTransaction()]",
        label_x=366.0,
        ctx="pur:zone_tx",
    )
    svg.arrow([(CX, 392), (CX, 444)])

    # 5. Поиск показа в БД
    svg.process(
        CX - 216, 444, 432, 40,
        [("Чтение актуального показа: findShow(db, show.id)", 11.0, True, INK)],
        ctx="pur:find_show",
    )
    svg.arrow([(CX, 484), (CX, 506)])

    def tx_decision_row(
        y: float,
        dw: float,
        dh: float,
        q_lines: Sequence[tuple[str, float, bool, str]],
        err_lines: Sequence[tuple[str, float, bool, str]],
        branch_right: str,
        branch_down: str,
        ctx_id: str,
    ) -> float:
        svg.decision(CX, y, dw, dh, q_lines, ctx=f"pur:{ctx_id}")
        mid_y = y + dh / 2.0
        svg.arrow([(CX + dw / 2, mid_y), (RX, mid_y)])
        svg.edge_label((CX + dw / 2 + RX) / 2.0, mid_y - 6, branch_right)

        eh = 42.0
        ey = mid_y - eh / 2.0
        svg.process(RX, ey, RW, eh, err_lines, fill=BG, ctx=f"pur:{ctx_id}_err")
        svg.polyline([(RX + RW, mid_y), (ERR_BUS, mid_y)])

        next_y = y + dh + 22.0
        svg.arrow([(CX, y + dh), (CX, next_y)])
        svg.edge_label(CX + 20, y + dh + 14, branch_down)
        return next_y

    y_cur = 506.0
    y_cur = tx_decision_row(
        y_cur, 290, 54,
        [("Показ существует в БД?", 11.0, True, INK)],
        [
            ("Откат (endTransaction)", 10.5, True, INK),
            ("«Показ не найден.»", 10.0, False, MUTED),
        ],
        "Нет", "Да", "d_exists",
    )

    y_cur = tx_decision_row(
        y_cur, 356, 62,
        [
            ("requireShowMatches:", 10.5, True, INK),
            ("playId, startsAt, hall, price совпали?", 10.5, False, INK),
        ],
        [
            ("Откат (endTransaction)", 10.5, True, INK),
            ("«Спектакль / время / зал / цена изменились...»", 10.0, False, MUTED),
        ],
        "Нет", "Да", "d_matches",
    )

    y_cur = tx_decision_row(
        y_cur, 384, 66,
        [
            ("validatePurchase(currentShow, seats, now):", 10.0, True, INK),
            ("startsAt > now, seats ≠ ∅, 1..capacity, цена?", 10.0, False, INK),
        ],
        [
            ("Откат (endTransaction)", 10.5, True, INK),
            ("«Продажа закончилась» / ошибка мест или цены", 10.0, False, MUTED),
        ],
        "Нет", "Да", "d_validate",
    )

    y_cur = tx_decision_row(
        y_cur, 344, 58,
        [
            ("requireRole(db, userId, role):", 10.5, True, INK),
            ("роль в users соответствует заказу?", 10.5, False, INK),
        ],
        [
            ("Откат (endTransaction)", 10.5, True, INK),
            ("«Нет прав для оформления заказа.»", 10.0, False, MUTED),
        ],
        "Нет", "Да", "d_role",
    )

    y_cur = tx_decision_row(
        y_cur, 366, 60,
        [
            ("Места свободны?", 11.0, True, INK),
            ("seats ∩ querySoldSeats(showId) == ∅", 10.0, False, MUTED),
        ],
        [
            ("Откат (endTransaction)", 10.5, True, INK),
            ("«Места уже проданы: ...» (status != 'REFUNDED')", 10.0, False, MUTED),
        ],
        "Нет", "Да", "d_free",
    )

    svg.process(
        CX - 242, y_cur, 484, 48,
        [
            ("insertOrder(): запись в таблицы orders и tickets", 11.0, True, INK),
            ("INSERT INTO orders (..., order_role);  цикл INSERT INTO tickets (status='SOLD')", 9.8, False, MUTED),
        ],
        ctx="pur:insert",
    )
    svg.arrow([(CX, y_cur + 48), (CX, y_cur + 68)])
    y_cur += 68.0

    y_cur = tx_decision_row(
        y_cur, 370, 62,
        [
            ("Возникло SQLiteConstraintException", 10.5, True, INK),
            ("(occupied_seats / check_ticket_seat)?", 10.0, False, MUTED),
        ],
        [
            ("Откат (endTransaction)", 10.5, True, INK),
            ("«Одно или несколько мест заняты или неверны.»", 9.8, False, MUTED),
        ],
        "Да", "Нет", "d_constraint",
    )

    svg.process(
        CX - 220, y_cur, 440, 40,
        [("Фиксация транзакции: setTransactionSuccessful(), endTransaction()", 10.8, True, INK)],
        fill=SOFT_BG,
        ctx="pur:commit",
    )
    tx_commit_bot = y_cur + 40.0

    # === После транзакции ===
    suc_cx = 236.0
    svg.arrow([(CX, tx_commit_bot), (CX, 1140), (suc_cx, 1140), (suc_cx, 1164)])
    svg.process(
        34, 1164, 404, 64,
        [
            ("Обновление состояния при успехе", 11.0, True, INK),
            ("selected = ∅; загрузка office.history(userId);", 10.2, False, MUTED),
            ("переход в «Мои билеты» (Page.HISTORY)", 10.2, False, MUTED),
        ],
        ctx="pur:success",
    )
    svg.arrow([(suc_cx, 1228), (suc_cx, 1378)])
    svg.terminator(
        suc_cx, 1378, 286, 42,
        [("Конец (заказ оформлен)", 11.5, True, INK)],
        ctx="pur:end_ok",
    )

    svg.zone(
        468, 1144, 540, 214,
        "Обработка ошибки в BookingViewModel.buy() [catch IllegalArgumentException]",
        ctx="pur:zone_catch",
    )

    svg.polyline([(ERR_BUS, 533), (ERR_BUS, 1184)])
    svg.arrow([(ERR_BUS, 1184), (988, 1184)])

    cat_cx = 738.0
    svg.process(
        488, 1164, 500, 40,
        [("Перечитывание афиши: shows = office.shows()", 11.0, True, INK)],
        ctx="pur:reload",
    )
    svg.arrow([(cat_cx, 1204), (cat_cx, 1224)])

    svg.decision(
        cat_cx, 1224, 344, 54,
        [("Показ найден в афише и playId прежний?", 10.5, True, INK)],
        ctx="pur:d_still",
    )
    svg.arrow([(cat_cx - 172, 1251), (596, 1251), (596, 1294)])
    svg.edge_label(570, 1245, "Нет")
    svg.process(
        486, 1294, 224, 50,
        [
            ("show = null; selected = ∅", 10.0, True, INK),
            ("возврат в Page.POSTER,", 9.8, False, MUTED),
            ("вывод ошибки message", 9.8, False, MUTED),
        ],
        ctx="pur:catch_gone",
    )

    svg.arrow([(cat_cx + 172, 1251), (866, 1251), (866, 1294)])
    svg.edge_label(904, 1245, "Да")
    svg.process(
        724, 1294, 266, 50,
        [
            ("Обновление show и sold", 10.0, True, INK),
            ("selected = seats − sold (при том же зале),", 9.5, False, MUTED),
            ("вывод ошибки message", 9.8, False, MUTED),
        ],
        ctx="pur:catch_keep",
    )

    svg.polyline([(596, 1344), (596, 1364), (866, 1364), (866, 1344)])
    svg.arrow([(cat_cx, 1364), (cat_cx, 1378)])
    svg.terminator(
        cat_cx, 1378, 286, 42,
        [("Конец (оформление отклонено)", 11.0, True, INK)],
        ctx="pur:end_err",
    )

    return svg.save("flow-purchase.svg")


# =============================================================================
# 3. Блок-схема работы кассира с билетом (DeskScreen, TicketDesk)
# =============================================================================

def build_ticket_flow() -> Path:
    W, H = 1228, 1216
    svg = SvgCanvas(W, H, "Блок-схема работы кассира с билетом (DeskScreen, TicketDesk)")

    TOP_CX = 386.0
    TOP_RX = 682.0
    TOP_RW = 486.0
    ERR_BUS = 1196.0

    # 1. Начало
    svg.terminator(
        TOP_CX, 24, 512, 46,
        [
            ("Начало: экран «Касса» (DeskScreen)", 12.0, True, INK),
            ("Ввод номера билета id и выбор операции кассира (BookingViewModel.loadDesk)", 10.0, False, MUTED),
        ],
        ctx="tkt:start",
    )
    svg.arrow([(TOP_CX, 70), (TOP_CX, 94)])

    # 2. requireCashier()
    svg.decision(
        TOP_CX, 94, 376, 58,
        [
            ("requireCashier():", 10.5, True, INK),
            ("роль в users == 'CASHIER'?", 10.5, False, INK),
        ],
        ctx="tkt:d_role",
    )
    svg.arrow([(TOP_CX + 188, 123), (TOP_RX, 123)])
    svg.edge_label(626, 117, "Нет")
    svg.process(
        TOP_RX, 102, TOP_RW, 42,
        [
            ("Откат / ошибка доступа", 10.5, True, INK),
            ("«Доступ разрешён только кассиру.»", 10.0, False, MUTED),
        ],
        ctx="tkt:err_role",
    )
    svg.polyline([(TOP_RX + TOP_RW, 123), (ERR_BUS, 123)])

    svg.arrow([(TOP_CX, 152), (TOP_CX, 176)])
    svg.edge_label(TOP_CX + 20, 166, "Да")

    # 3. Проверка номера и поиск билета в БД
    svg.decision(
        TOP_CX, 176, 396, 62,
        [
            ("id > 0 и билет найден в БД", 10.8, True, INK),
            ("(readTicket: JOIN shows, plays, halls)?", 10.0, False, MUTED),
        ],
        ctx="tkt:d_found",
    )
    svg.arrow([(TOP_CX + 198, 207), (TOP_RX, 207)])
    svg.edge_label(630, 201, "Нет")
    svg.process(
        TOP_RX, 186, TOP_RW, 42,
        [
            ("Ошибка проверки номера", 10.5, True, INK),
            ("«Укажите корректный номер билета.» / «Билет не найден.»", 10.0, False, MUTED),
        ],
        ctx="tkt:err_found",
    )
    svg.polyline([(TOP_RX + TOP_RW, 207), (ERR_BUS, 207)])

    # Координаты 3 колонок операций кассира
    C1_X, C1_W, C1_CX = 28.0, 244.0, 150.0
    C2_X, C2_W, C2_DCX, C2_RX, C2_RW = 294.0, 432.0, 408.0, 540.0, 174.0
    C3_X, C3_W, C3_DCX, C3_RX, C3_RW = 748.0, 426.0, 860.0, 992.0, 170.0

    # Распределительная шина y = 264 -> стрелки приходят на верхнюю границу заголовка каждой колонки (y = 304)
    svg.polyline([(TOP_CX, 238), (TOP_CX, 264)])
    svg.edge_label(TOP_CX + 20, 252, "Да")
    svg.polyline([(C1_CX, 264), (C3_DCX, 264)])
    svg.arrow([(C1_CX, 264), (C1_CX, 304)])
    svg.arrow([(C2_DCX, 264), (C2_DCX, 304)])
    svg.arrow([(C3_DCX, 264), (C3_DCX, 304)])

    svg.edge_label(C1_CX, 286, "Поиск", size=10.0)
    svg.edge_label(C2_DCX, 286, "Проход", size=10.0)
    svg.edge_label(C3_DCX, 286, "Возврат (после AlertDialog)", size=10.0)

    # Компактные колонки: y = 304..828 (высота 524px, без пустых провалов, стрелки не пересекают заголовки!)
    COL_Y = 304.0
    COL_H = 524.0
    HDR_H = 30.0

    def draw_col_frame(x: float, w: float, title: str, ctx_id: str) -> None:
        svg.rect(x, COL_Y, w, COL_H, fill=ZONE_BG, stroke=SUBTLE, sw=1.1, dash="6 4")
        svg.rect(x, COL_Y, w, HDR_H, fill=HDR_BG, stroke=STROKE, sw=1.15)
        check_fit(title, w - 16, 10.5, ctx_id, bold=True)
        svg.text(x + w / 2.0, COL_Y + 19.5, title, size=10.5, bold=True, fill=INK, anchor="middle")

    # --- Колонка 1: ПОИСК ---
    draw_col_frame(C1_X, C1_W, "Поиск: TicketDesk.find(id)", "tkt:z_find")
    svg.arrow([(C1_CX, COL_Y + HDR_H), (C1_CX, 356)])

    svg.process(
        42, 356, 216, 114,
        [
            ("Формирование TicketInfo", 11.0, True, INK),
            ("номер, статус (SOLD /", 10.0, False, MUTED),
            ("USED / REFUNDED),", 10.0, False, MUTED),
            ("спектакль, зал, дата МСК,", 10.0, False, MUTED),
            ("место (ряд, кресло), цена", 10.0, False, MUTED),
        ],
        ctx="tkt:find_info",
    )
    svg.arrow([(C1_CX, 470), (C1_CX, 502)])

    svg.process(
        42, 502, 216, 152,
        [
            ("Отображение в DeskScreen", 10.8, True, INK),
            ("• status == 'SOLD':", 10.0, True, INK),
            ("  кнопка «Отметить проход»", 9.8, False, MUTED),
            ("• SOLD и now < startsAt:", 10.0, True, INK),
            ("  «Оформить возврат»", 9.8, False, MUTED),
            ("  (подтверждение AlertDialog)", 9.5, False, MUTED),
            ("• USED / REFUNDED: просмотр", 9.8, False, MUTED),
        ],
        ctx="tkt:find_ui",
    )
    svg.arrow([(C1_CX, 654), (C1_CX, 748)])

    svg.process(
        42, 748, 216, 58,
        [
            ("Возврат TicketInfo", 11.0, True, INK),
            ("(изменений в БД нет)", 10.0, False, MUTED),
        ],
        fill=SOFT_BG,
        ctx="tkt:find_done",
    )

    # --- Вспомогательный генератор транзакционной колонки (admit / refund) ---
    def draw_tx_column(
        zx: float,
        zw: float,
        dcx: float,
        rx: float,
        rw: float,
        zone_title: str,
        status_err: Sequence[tuple[str, float, bool, str]],
        time_q: Sequence[tuple[str, float, bool, str]],
        time_err: Sequence[tuple[str, float, bool, str]],
        upd_lines: Sequence[tuple[str, float, bool, str]],
        commit_lines: Sequence[tuple[str, float, bool, str]],
        tag: str,
    ) -> None:
        draw_col_frame(zx, zw, zone_title, f"tkt:z_{tag}")
        svg.arrow([(dcx, COL_Y + HDR_H), (dcx, 356)])

        # Шаг 1: status == 'SOLD'?
        y1 = 356.0
        svg.decision(
            dcx, y1, 204, 62,
            [
                ("Текущий статус", 10.5, True, INK),
                ("status == 'SOLD'?", 10.5, True, INK),
            ],
            ctx=f"tkt:{tag}_d1",
        )
        svg.arrow([(dcx + 102, y1 + 31), (rx, y1 + 31)])
        svg.edge_label((dcx + 102 + rx) / 2.0, y1 + 25, "Нет", size=9.6)
        svg.terminator(rx + rw / 2, y1 + 4, rw, 54, status_err, fill=BG, ctx=f"tkt:{tag}_e1")

        svg.arrow([(dcx, y1 + 62), (dcx, 444)])
        svg.edge_label(dcx + 18, 434, "Да", size=9.6)

        # Шаг 2: проверка времени показа
        y2 = 444.0
        svg.decision(dcx, y2, 212, 68, time_q, ctx=f"tkt:{tag}_d2")
        svg.arrow([(dcx + 106, y2 + 34), (rx, y2 + 34)])
        svg.edge_label((dcx + 106 + rx) / 2.0, y2 + 28, "Нет", size=9.6)
        svg.terminator(rx + rw / 2, y2 + 7, rw, 54, time_err, fill=BG, ctx=f"tkt:{tag}_e2")

        svg.arrow([(dcx, y2 + 68), (dcx, 538)])
        svg.edge_label(dcx + 18, 528, "Да", size=9.6)

        # Шаг 3: условный UPDATE
        y3 = 538.0
        svg.process(zx + 14, y3, zw - 28, 70, upd_lines, ctx=f"tkt:{tag}_upd")
        svg.arrow([(dcx, y3 + 70), (dcx, 634)])

        # Шаг 4: updated == 1?
        y4 = 634.0
        svg.decision(
            dcx, y4, 204, 62,
            [
                ("Обновлена 1 строка", 10.5, True, INK),
                ("(updated == 1)?", 10.5, False, MUTED),
            ],
            ctx=f"tkt:{tag}_d3",
        )
        svg.arrow([(dcx + 102, y4 + 31), (rx, y4 + 31)])
        svg.edge_label((dcx + 102 + rx) / 2.0, y4 + 25, "Нет", size=9.6)
        svg.terminator(
            rx + rw / 2, y4 + 4, rw, 54,
            [
                ("Откат → ошибка", 9.8, True, INK),
                ("«Билет уже обработан.", 9.0, False, MUTED),
                ("Обновите данные.»", 9.0, False, MUTED),
            ],
            fill=BG,
            ctx=f"tkt:{tag}_e3",
        )

        svg.arrow([(dcx, y4 + 62), (dcx, 748)])
        svg.edge_label(dcx + 18, 722, "Да", size=9.6)

        # Шаг 5: COMMIT
        svg.process(zx + 14, 748, zw - 28, 58, commit_lines, fill=SOFT_BG, ctx=f"tkt:{tag}_ok")

    draw_tx_column(
        C2_X, C2_W, C2_DCX, C2_RX, C2_RW,
        "Проход: TicketDesk.admit(id) [транзакция]",
        [
            ("Откат → ошибка", 9.8, True, INK),
            ("USED: «уже использован»", 8.8, False, MUTED),
            ("REFUNDED: «возвращён»", 8.8, False, MUTED),
        ],
        [
            ("now < endsAt?", 10.8, True, INK),
            ("(startsAt + duration × 60)", 9.5, False, MUTED),
        ],
        [
            ("Откат → ошибка", 9.8, True, INK),
            ("«Показ уже закончился.»", 8.8, False, MUTED),
            ("(или переполнение)", 8.8, False, MUTED),
        ],
        [
            ("Условный UPDATE в таблице tickets (transitionTicket)", 10.5, True, INK),
            ("SET status = 'USED', processed_by = cashierId, processed_at = now", 9.8, False, MUTED),
            ("WHERE id = ? AND status = 'SOLD'", 10.0, True, INK),
        ],
        [
            ("Фиксация транзакции (setTransactionSuccessful)", 10.5, True, INK),
            ("Возврат TicketInfo(status = 'USED')", 10.0, False, MUTED),
        ],
        "admit",
    )

    draw_tx_column(
        C3_X, C3_W, C3_DCX, C3_RX, C3_RW,
        "Возврат: TicketDesk.refund(id) [транзакция]",
        [
            ("Откат → ошибка", 9.8, True, INK),
            ("USED: «нельзя вернуть»", 8.8, False, MUTED),
            ("REFUNDED: «возвращён»", 8.8, False, MUTED),
        ],
        [
            ("now < startsAt?", 10.8, True, INK),
            ("(до начала показа)", 9.8, False, MUTED),
        ],
        [
            ("Откат → ошибка", 9.8, True, INK),
            ("«Возврат возможен", 8.8, False, MUTED),
            ("только до начала.»", 8.8, False, MUTED),
        ],
        [
            ("Условный UPDATE без DELETE (transitionTicket)", 10.5, True, INK),
            ("SET status = 'REFUNDED', processed_by = cashierId, processed_at = now", 9.5, False, MUTED),
            ("WHERE id = ? AND status = 'SOLD'", 10.0, True, INK),
        ],
        [
            ("Фиксация транзакции (setTransactionSuccessful)", 10.5, True, INK),
            ("Строка сохранена; место свободно (индекс occupied_seats)", 9.6, False, MUTED),
        ],
        "refund",
    )

    # Объединение успешных веток в loadDesk -> occupancy()
    merge_y = 856.0
    svg.polyline([(C1_CX, 806), (C1_CX, merge_y), (C3_DCX, merge_y), (C3_DCX, 806)])
    svg.polyline([(C2_DCX, 806), (C2_DCX, merge_y)])
    svg.arrow([(444, merge_y), (444, 882)])

    svg.process(
        112, 882, 664, 54,
        [
            ("BookingViewModel.loadDesk(): вызов desk.occupancy()", 11.2, True, INK),
            ("Пересчёт занятых (SOLD + USED) и прошедших (USED) по каждому показу, обновление Page.DESK", 9.8, False, MUTED),
        ],
        ctx="tkt:occ",
    )

    # Обработка ошибок справа (подключена к верхней шине ошибок ERR_BUS)
    svg.polyline([(ERR_BUS, 123), (ERR_BUS, 909)])
    svg.arrow([(ERR_BUS, 909), (1174, 909)])
    svg.process(
        812, 882, 362, 54,
        [
            ("Обработка исключения в ViewModel", 10.8, True, INK),
            ("ticket = null; вывод message об ошибке", 9.8, False, MUTED),
            ("(аналогично при откате admit / refund)", 9.5, False, MUTED),
        ],
        dash="4 3",
        ctx="tkt:err_vm",
    )

    # Общий терминатор «Конец»
    svg.polyline([(444, 936), (444, 960), (993, 960), (993, 936)])
    svg.arrow([(614, 960), (614, 980)])
    svg.terminator(614, 980, 220, 38, [("Конец", 11.5, True, INK)], ctx="tkt:end")

    # === Нижняя полоса: Жизненный цикл статуса билета (tickets.status) ===
    sy = 1046.0
    svg.rect(28, sy, 1146, 142, fill=BG, stroke=STROKE, sw=1.2)
    svg.rect(28, sy, 1146, 30, fill=HDR_BG, stroke=STROKE, sw=1.2)
    svg.text(601, sy + 19.5, "Переходы состояний билета (таблица tickets, поле status)",
             size=11.5, bold=True, fill=INK, anchor="middle")

    svg.rect(60, sy + 56, 210, 56, fill=SOFT_BG, stroke=STROKE, sw=1.35, rx=4.0)
    svg.text_lines(165, sy + 84, [
        ("SOLD", 12.0, True, INK),
        ("Продан (активный статус)", 10.0, False, MUTED),
    ], ctx="tkt:st_sold")

    svg.rect(524, sy + 42, 260, 40, fill=BG, stroke=STROKE, sw=1.35, rx=4.0)
    svg.text_lines(654, sy + 62, [
        ("USED — Использован (конечный)", 10.8, True, INK),
    ], ctx="tkt:st_used")

    svg.rect(524, sy + 90, 260, 40, fill=BG, stroke=STROKE, sw=1.35, rx=4.0)
    svg.text_lines(654, sy + 110, [
        ("REFUNDED — Возвращён (конечный)", 10.8, True, INK),
    ], ctx="tkt:st_ref")

    svg.arrow([(270, sy + 72), (314, sy + 72), (314, sy + 62), (524, sy + 62)])
    svg.text(418, sy + 54, "admit() — до окончания показа", size=9.8, bold=True, fill=INK, anchor="middle")

    svg.arrow([(270, sy + 96), (314, sy + 96), (314, sy + 110), (524, sy + 110)])
    svg.text(418, sy + 125, "refund() — до начала показа", size=9.8, bold=True, fill=INK, anchor="middle")

    svg.line(812, sy + 30, 812, sy + 142, stroke=DIVIDER, sw=1.0)
    notes_st = [
        ("При admit() и refund():", True, INK),
        ("• фиксируются processed_by и processed_at;", False, MUTED),
        ("• строка REFUNDED не удаляется из БД;", False, MUTED),
        ("• повторная продажа места создаёт новую", False, MUTED),
        ("  строку tickets с новым id.", False, MUTED),
    ]
    for i, (txt, b, col) in enumerate(notes_st):
        check_fit(txt, 344, 9.8, f"tkt:st_n{i}", bold=b)
        svg.text(826, sy + 54 + i * 17.5, txt, size=9.8, bold=b, fill=col, anchor="start")

    return svg.save("flow-ticket.svg")


# =============================================================================
# 4. Блок-схема проверки расписания на пересечение показов (Catalog.checkSchedule)
# =============================================================================

def build_schedule_flow() -> Path:
    W, H = 1148, 1364
    svg = SvgCanvas(W, H, "Блок-схема проверки расписания на пересечение показов")

    # === Верхняя зона: Транзакция администратора (два входа: saveSlot и savePlay) ===
    svg.zone(32, 24, 1084, 370, "Транзакция администратора: Catalog.inTransaction { requireAdmin(); ... }", ctx="sch:z_adm")

    svg.rect(52, 46, 1044, 28, fill=SOFT_BG, stroke=DIVIDER, sw=1.0)
    svg.text(574, 64, "В начале транзакции: requireAdmin() — проверка role == 'ADMIN' в таблице users (иначе откат с ошибкой доступа)",
             size=10.2, bold=True, fill=INK, anchor="middle")

    # --- Левая ветка: saveSlot(item) ---
    LCX = 196.0
    LRX, LRW = 376.0, 178.0

    svg.terminator(
        298, 88, 492, 38,
        [("Вход 1: Catalog.saveSlot(item) — создание (id = 0) или правка показа", 10.5, True, INK)],
        ctx="sch:slot_in",
    )
    svg.arrow([(LCX, 126), (LCX, 144)])

    svg.decision(
        LCX, 144, 266, 62,
        [
            ("id ≥ 0, startsAt > now,", 10.0, True, INK),
            ("цена 1..10⁶, play и hall есть?", 10.0, False, INK),
        ],
        ctx="sch:slot_d1",
    )
    svg.arrow([(LCX + 133, 175), (LRX, 175)])
    svg.edge_label(352, 169, "Нет", size=9.5)
    svg.terminator(
        LRX + LRW / 2, 154, LRW, 42,
        [
            ("Откат транзакции", 9.8, True, INK),
            ("ошибка валидации", 9.2, False, MUTED),
        ],
        fill=BG,
        ctx="sch:slot_e1",
    )

    svg.arrow([(LCX, 206), (LCX, 224)])
    svg.edge_label(LCX + 18, 217, "Да", size=9.5)

    svg.decision(
        LCX, 224, 276, 66,
        [
            ("Если id > 0 и hasTickets:", 10.0, True, INK),
            ("startsAt, playId, hallId прежние?", 9.8, False, INK),
        ],
        ctx="sch:slot_d2",
    )
    svg.arrow([(LCX + 138, 257), (LRX, 257)])
    svg.edge_label(354, 251, "Нет", size=9.5)
    svg.terminator(
        LRX + LRW / 2, 234, LRW, 46,
        [
            ("Откат транзакции", 9.8, True, INK),
            ("меняется только цена", 9.0, False, MUTED),
        ],
        fill=BG,
        ctx="sch:slot_e2",
    )

    svg.arrow([(LCX, 290), (LCX, 308)])
    svg.edge_label(LCX + 18, 301, "Да", size=9.5)

    svg.process(
        52, 308, 292, 42,
        [
            ("INSERT INTO shows (id = 0)", 10.2, True, INK),
            ("или UPDATE shows (id > 0)", 10.0, False, MUTED),
        ],
        ctx="sch:slot_sql",
    )

    # --- Правая ветка: savePlay(item) ---
    RCX = 746.0
    RRX, RRW = 924.0, 174.0

    svg.terminator(
        844, 88, 504, 38,
        [("Вход 2: Catalog.savePlay(item) — создание (id = 0) или правка спектакля", 10.5, True, INK)],
        ctx="sch:play_in",
    )
    svg.arrow([(RCX, 126), (RCX, 144)])

    svg.decision(
        RCX, 144, 268, 62,
        [
            ("id ≥ 0, title ≠ \"\", genre есть,", 10.0, True, INK),
            ("duration 1..1440, age ∈ {0..18}?", 9.8, False, INK),
        ],
        ctx="sch:play_d1",
    )
    svg.arrow([(RCX + 134, 175), (RRX, 175)])
    svg.edge_label(902, 169, "Нет", size=9.5)
    svg.terminator(
        RRX + RRW / 2, 154, RRW, 42,
        [
            ("Откат транзакции", 9.8, True, INK),
            ("ошибка валидации", 9.2, False, MUTED),
        ],
        fill=BG,
        ctx="sch:play_e1",
    )

    svg.arrow([(RCX, 206), (RCX, 224)])
    svg.edge_label(RCX + 18, 217, "Да", size=9.5)

    svg.process(
        596, 224, 300, 44,
        [
            ("INSERT INTO plays (id = 0) или", 10.2, True, INK),
            ("чтение previousDuration + UPDATE plays", 9.8, False, MUTED),
        ],
        ctx="sch:play_sql",
    )
    svg.arrow([(RCX, 268), (RCX, 286)])

    svg.decision(
        RCX, 286, 268, 64,
        [
            ("id > 0 и длительность", 10.2, True, INK),
            ("изменилась (prev ≠ duration)?", 10.0, False, INK),
        ],
        ctx="sch:play_d2",
    )
    svg.arrow([(RCX + 134, 318), (RRX, 318)])
    svg.edge_label(902, 312, "Нет", size=9.5)
    svg.terminator(
        RRX + RRW / 2, 294, RRW, 48,
        [
            ("Проверка не нужна", 9.8, True, INK),
            ("COMMIT (saved++)", 9.4, False, MUTED),
        ],
        ctx="sch:play_skip",
    )

    # Объединение saveSlot и savePlay (при смене duration) -> вход в checkSchedule
    MCX = 438.0
    svg.polyline([(LCX, 350), (LCX, 376), (RCX, 376), (RCX, 350)])
    svg.edge_label(RCX + 20, 365, "Да", size=9.5)

    # === Средняя зона: Алгоритм checkSchedule(message) (заголовок справа от стрелки MCX=438!) ===
    svg.zone(
        32, 412, 1084, 594,
        "Алгоритм checkSchedule(message) — один проход по отсортированным показам O(N log N)",
        label_x=466.0,
        ctx="sch:z_alg",
    )
    svg.arrow([(MCX, 376), (MCX, 434)])

    # 1. SQL-выборка
    svg.process(
        118, 434, 640, 56,
        [
            ("SQL-выборка всех показов (с учётом незафиксированных INSERT / UPDATE):", 10.5, True, INK),
            ("SELECT s.hall_id, s.starts_at, p.duration FROM shows s JOIN plays p ON p.id = s.play_id", 9.5, False, MUTED),
            ("ORDER BY s.hall_id, s.starts_at, s.id", 9.5, True, MUTED),
        ],
        ctx="sch:sql",
    )
    svg.arrow([(MCX, 490), (MCX, 512)])

    # 2. Инициализация переменных
    svg.process(
        214, 512, 448, 40,
        [("Инициализация: previousHallId = null;  previousEnd = Long.MIN_VALUE", 10.5, True, INK)],
        ctx="sch:init",
    )
    svg.arrow([(MCX, 552), (MCX, 574)])

    # 3. Цикл while (cursor.moveToNext())
    ER_X, ER_W = 690.0, 406.0
    svg.decision(
        MCX, 574, 304, 60,
        [
            ("Есть следующая строка курсора", 10.5, True, INK),
            ("(cursor.moveToNext())?", 10.0, False, MUTED),
        ],
        ctx="sch:d_loop",
    )
    svg.arrow([(MCX + 152, 604), (ER_X, 604)])
    svg.edge_label(638, 598, "Нет")
    svg.terminator(
        ER_X + ER_W / 2, 574, ER_W, 60,
        [
            ("Конфликтов нет: setTransactionSuccessful() (COMMIT)", 10.2, True, INK),
            ("обновление CatalogData и счётчика saved++ → Конец", 9.6, False, MUTED),
        ],
        ctx="sch:ok",
    )

    svg.arrow([(MCX, 634), (MCX, 656)])
    svg.edge_label(MCX + 18, 647, "Да")

    svg.process(
        252, 656, 372, 38,
        [("Чтение строки курсора: hallId, start, duration", 10.5, True, INK)],
        ctx="sch:read",
    )
    svg.arrow([(MCX, 694), (MCX, 716)])

    # 4. Смена зала?
    svg.decision(
        MCX, 716, 290, 58,
        [("Сменился зал (hallId != previousHallId)?", 10.5, True, INK)],
        ctx="sch:d_hall",
    )
    svg.arrow([(MCX + 145, 745), (ER_X, 745)])
    svg.edge_label(638, 739, "Да")
    svg.process(
        ER_X, 722, 344, 46,
        [
            ("Сброс границы для нового зала:", 10.2, True, INK),
            ("previousHallId = hallId;  previousEnd = Long.MIN_VALUE", 9.6, False, MUTED),
        ],
        ctx="sch:reset_hall",
    )
    svg.arrow([(ER_X + 172, 768), (ER_X + 172, 790), (MCX, 790)])

    svg.arrow([(MCX, 774), (MCX, 804)])
    svg.edge_label(MCX - 24, 787, "Нет")

    # 5. Проверка пересечения start >= previousEnd
    svg.decision(
        MCX, 804, 326, 64,
        [
            ("Интервал не пересекается", 10.5, True, INK),
            ("(start >= previousEnd)?", 10.5, True, INK),
        ],
        ctx="sch:d_overlap",
    )
    svg.arrow([(MCX + 163, 836), (ER_X, 836)])
    svg.edge_label(644, 830, "Нет")
    svg.terminator(
        ER_X + ER_W / 2, 806, ER_W, 60,
        [
            ("throw IllegalArgumentException(message) → откат SQLite", 10.0, True, INK),
            ("«Показ пересекается...» / «Изменение длительности...»; форма открыта", 9.2, False, MUTED),
        ],
        ctx="sch:err_overlap",
    )

    svg.arrow([(MCX, 868), (MCX, 896)])
    svg.edge_label(MCX + 18, 884, "Да")

    # 6. Расчёт окончания (сужен до 380px, чтобы между 628 и 690 было 62px для подписи overflow!)
    svg.process(
        248, 896, 380, 50,
        [
            ("previousEnd = endSeconds(start, duration)", 10.5, True, INK),
            ("Math.addExact(start, duration × 60)", 9.8, False, MUTED),
        ],
        ctx="sch:end_sec",
    )
    svg.arrow([(628, 921), (ER_X, 921)], dash="4 3")
    svg.edge_label(658, 914, "overflow", bold=False, size=9.0)
    svg.process(
        ER_X, 899, ER_W, 44,
        [
            ("При ArithmeticException — откат транзакции", 10.0, True, INK),
            ("«Некорректное время окончания показа.»", 9.6, False, MUTED),
        ],
        dash="4 3",
        ctx="sch:err_ovf",
    )

    # Цикл назад (левый коридор x = 104)
    svg.arrow([(MCX, 946), (MCX, 982), (104, 982), (104, 604), (MCX - 152, 604)])
    svg.edge_label(188, 597, "следующая строка", bold=False, size=9.8)

    # === Нижняя секция: Монохромные примеры на шкале времени (18:00 – 23:00 МСК) ===
    ty = 1028.0
    svg.rect(32, ty, 1084, 310, fill=BG, stroke=STROKE, sw=1.2)
    svg.rect(32, ty, 1084, 30, fill=HDR_BG, stroke=STROKE, sw=1.2)
    svg.text(574, ty + 19.5, "Примеры проверки интервалов на шкале времени (18:00 – 23:00 МСК)",
             size=11.5, bold=True, fill=INK, anchor="middle")

    svg.add_def(
        '<pattern id="hatch" width="6" height="6" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">'
        f'<line x1="0" y1="0" x2="0" y2="6" stroke="{STROKE}" stroke-width="1.2"/>'
        "</pattern>"
    )

    def draw_timeline_case(
        x: float,
        w: float,
        title: str,
        verdict: str,
        bars: Sequence[tuple[str, float, float, str, str]],
        overlap: tuple[float, float] | None = None,
    ) -> None:
        y = ty + 46.0
        ch = 246.0
        svg.rect(x, y, w, ch, fill=BG, stroke=STROKE, sw=1.1)
        svg.rect(x, y, w, 28, fill=SOFT_BG, stroke=STROKE, sw=1.1)
        check_fit(title, w - 16, 10.2, f"sch:tl:{title}", bold=True)
        svg.text(x + 10, y + 18, title, size=10.2, bold=True, fill=INK, anchor="start")

        pad_l, pad_r = 18.0, 18.0
        ax1, ax2 = x + pad_l, x + w - pad_r
        axis_y = y + 184.0
        svg.line(ax1, axis_y, ax2, axis_y, stroke=STROKE, sw=1.15)

        def hx(hour: float) -> float:
            return ax1 + (hour - 18.0) / 5.0 * (ax2 - ax1)

        for hr in range(18, 24):
            tx = hx(float(hr))
            svg.line(tx, y + 40, tx, axis_y, stroke="#E2E2E2", sw=0.9, dash="3 3")
            svg.line(tx, axis_y - 4, tx, axis_y + 4, stroke=STROKE, sw=1.1)
            svg.text(tx, axis_y + 18, f"{hr}:00", size=9.5, fill=MUTED, anchor="middle")

        # Бар 1 (верхний, подпись НАД полосой), Бар 2 (нижний, подпись ПОД полосой) — никогда не пересекаются со штриховкой!
        bar_ys = [y + 56.0, y + 104.0]
        bh = 28.0
        for idx, (lbl, h1, h2, fill, pos) in enumerate(bars):
            bx1, bx2 = hx(h1), hx(h2)
            by = bar_ys[idx]
            svg.rect(bx1, by, bx2 - bx1, bh, fill=fill, stroke=STROKE, sw=1.2)
            check_fit(lbl, w - 24, 9.6, f"sch:bar:{lbl}")
            ly_txt = (by - 6.0) if pos == "above" else (by + bh + 14.0)
            svg.text((bx1 + bx2) / 2.0, ly_txt, lbl, size=9.6, bold=True, fill=INK, anchor="middle")

        if overlap is not None:
            ox1, ox2 = hx(overlap[0]), hx(overlap[1])
            svg.rect(ox1, bar_ys[0], ox2 - ox1, (bar_ys[1] + bh) - bar_ys[0],
                     fill="url(#hatch)", stroke=STROKE, sw=1.25, dash="3 2")
            svg.edge_label((ox1 + ox2) / 2.0, bar_ys[0] + bh + 14.0, "конфликт", bold=True, size=9.0)

        svg.line(x, y + ch - 30, x + w, y + ch - 30, stroke=DIVIDER, sw=1.0)
        check_fit(verdict, w - 16, 10.2, f"sch:verd:{verdict}", bold=True)
        svg.text(x + w / 2.0, y + ch - 11, verdict, size=10.2, bold=True, fill=INK, anchor="middle")

    draw_timeline_case(
        52, 336,
        "1. Пересечение в одном зале",
        "Итог: start < previousEnd → ОТКАТ",
        [
            ("Малый зал: 19:00–21:00", 19.0, 21.0, "#E4E4E4", "above"),
            ("Малый зал: 20:30–22:00", 20.5, 22.0, "#CCCCCC", "below"),
        ],
        overlap=(20.5, 21.0),
    )

    draw_timeline_case(
        406, 336,
        "2. Стык встык в одном зале",
        "Итог: start == previousEnd → ДОПУСТИМО",
        [
            ("Малый зал: 19:00–21:00", 19.0, 21.0, "#E4E4E4", "above"),
            ("Малый зал: 21:00–22:30", 21.0, 22.5, "#F7F7F7", "below"),
        ],
    )

    draw_timeline_case(
        760, 336,
        "3. Параллельно в разных залах",
        "Итог: смена hall_id (сброс) → ДОПУСТИМО",
        [
            ("Большой зал: 19:00–21:00", 19.0, 21.0, "#E4E4E4", "above"),
            ("Камерный зал: 19:00–20:45", 19.0, 20.75, "#F7F7F7", "below"),
        ],
    )

    return svg.save("flow-schedule.svg")


def export_png(svg_paths: Iterable[Path], density: int = 192) -> list[Path]:
    """Экспортирует SVG в растровый PNG (density=192 соответствует 2× относительно 96 DPI)."""
    png_paths: list[Path] = []
    for svg_path in svg_paths:
        png_path = svg_path.with_suffix(".png")
        cmd = [
            "magick",
            "-density", str(density),
            "-background", "white",
            str(svg_path),
            "-alpha", "remove",
            "-alpha", "off",
            str(png_path),
        ]
        subprocess.run(cmd, check=True)
        png_paths.append(png_path)
    return png_paths


# =============================================================================
# 5. Архитектура системы (по образцу Рисунка 1 ПЗ Волкова, стр. 17)
# =============================================================================

def build_architecture_diagram() -> Path:
    W, H = 900, 628
    svg = SvgCanvas(W, H, "Архитектура мобильного приложения «Театральная касса»")

    # Внешний контур автономного Android-приложения
    app_x, app_y, app_w, app_h = 20.0, 18.0, 860.0, 592.0
    svg.rect(app_x, app_y, app_w, app_h, fill=BG, stroke=STROKE, sw=1.7, rx=10.0)
    app_title = "Автономное Android-приложение «Театральная касса»"
    check_fit(app_title, app_w - 40, 17.5, "arch:app_title", bold=True)
    svg.text(W / 2.0, app_y + 30.0, app_title, size=17.5, bold=True, fill=INK, anchor="middle")

    # --- Слой 1: Интерфейс пользователя (Jetpack Compose) ---
    ui_x, ui_y, ui_w, ui_h = 42.0, 64.0, 816.0, 134.0
    svg.rect(ui_x, ui_y, ui_w, ui_h, fill=BG, stroke=STROKE, sw=1.5, rx=8.0)
    svg.text(W / 2.0, ui_y + 25.0, "Интерфейс пользователя (Jetpack Compose)", size=15.0, bold=True, fill=INK, anchor="middle")

    card_y, card_h = ui_y + 38.0, 82.0
    ui_cards = [
        (58.0, 250.0, "Экраны гостя и зрителя", [
            "Афиша, схема зала,",
            "мои билеты, кабинет",
        ]),
        (325.0, 250.0, "Экран кассира", [
            "Продажа, поиск билета,",
            "проход, возврат, залы",
        ]),
        (592.0, 250.0, "Экраны администратора", [
            "Жанры, спектакли, показы,",
            "залы и роли кассиров",
        ]),
    ]
    for cx, cw, title, lines in ui_cards:
        svg.rect(cx, card_y, cw, card_h, fill=BG, stroke=STROKE, sw=1.25, rx=6.0)
        check_fit(title, cw - 16, 13.8, f"arch:ui:{title}", bold=True)
        svg.text(cx + cw / 2.0, card_y + 23.0, title, size=13.8, bold=True, fill=INK, anchor="middle")
        svg.line(cx + 12.0, card_y + 32.0, cx + cw - 12.0, card_y + 32.0, stroke=DIVIDER, sw=0.95)
        ly = card_y + 52.0
        for line in lines:
            check_fit(line, cw - 16, 12.8, f"arch:ui_line:{line}")
            svg.text(cx + cw / 2.0, ly, line, size=12.8, fill=MUTED, anchor="middle")
            ly += 18.0

    # --- Связи UI <-> BookingViewModel ---
    y_ui_bot = ui_y + ui_h
    vm_y, vm_h = 246.0, 74.0
    svg.arrow([(355.0, y_ui_bot), (355.0, vm_y)], stroke=LINE, sw=1.5, head_size=8.5)
    svg.edge_label(343.0, (y_ui_bot + vm_y) / 2.0 + 4.5, "Действия пользователя", anchor="end", bold=False, size=13.0)

    svg.arrow([(545.0, vm_y), (545.0, y_ui_bot)], stroke=LINE, sw=1.5, head_size=8.5)
    svg.edge_label(557.0, (y_ui_bot + vm_y) / 2.0 + 4.5, "Состояние экранов", anchor="start", bold=False, size=13.0)

    # --- Слой 2: BookingViewModel ---
    vm_x, vm_w = 88.0, 724.0
    svg.rect(vm_x, vm_y, vm_w, vm_h, fill=BG, stroke=STROKE, sw=1.5, rx=8.0)
    svg.text(W / 2.0, vm_y + 28.0, "BookingViewModel", size=15.5, bold=True, fill=INK, anchor="middle")
    svg.line(vm_x + 24.0, vm_y + 38.0, vm_x + vm_w - 24.0, vm_y + 38.0, stroke=DIVIDER, sw=0.95)
    vm_sub = "Состояние экранов, навигация по ролям, фоновая работа с БД"
    check_fit(vm_sub, vm_w - 30, 13.0, "arch:vm_sub")
    svg.text(W / 2.0, vm_y + 59.0, vm_sub, size=13.0, fill=MUTED, anchor="middle")

    # --- Связь BookingViewModel <-> Модули предметной области ---
    y_vm_bot = vm_y + vm_h
    bus_y = 354.0
    dal_y, dal_h = 382.0, 118.0
    dal_x, dal_w = 42.0, 816.0

    svg.arrow([(W / 2.0, bus_y), (W / 2.0, y_vm_bot)], stroke=LINE, sw=1.5, head_size=8.5)
    svg.edge_label(W / 2.0 - 14.0, (y_vm_bot + bus_y) / 2.0 + 4.0, "Запросы сценариев", anchor="end", bold=False, size=12.8)
    svg.edge_label(W / 2.0 + 14.0, (y_vm_bot + bus_y) / 2.0 + 4.0, "Данные и результаты", anchor="start", bold=False, size=12.8)

    repo_specs = [
        (56.0, 186.0, "BoxOffice", ["Афиша, заказы", "и история"]),
        (256.0, 186.0, "Accounts", ["Вход, регистрация", "и роли"]),
        (456.0, 186.0, "Catalog", ["Жанры, спектакли,", "залы, расписание"]),
        (656.0, 186.0, "TicketDesk", ["Проверка, возврат", "и загрузка залов"]),
    ]
    repo_centers = [rx + rw / 2.0 for rx, rw, _, _ in repo_specs]

    # --- Слой 3: Модули предметной области ---
    svg.rect(dal_x, dal_y, dal_w, dal_h, fill=BG, stroke=STROKE, sw=1.5, rx=8.0)
    svg.text(W / 2.0, dal_y + 24.0, "Модули предметной области и доступа к данным", size=15.0, bold=True, fill=INK, anchor="middle")

    svg.line(repo_centers[0], bus_y, repo_centers[-1], bus_y, stroke=LINE, sw=1.5)
    for rcx in repo_centers:
        svg.arrow([(rcx, bus_y), (rcx, dal_y)], stroke=LINE, sw=1.45, head_size=8.5)

    rc_y, rc_h = dal_y + 36.0, 70.0
    for rx, rw, title, lines in repo_specs:
        svg.rect(rx, rc_y, rw, rc_h, fill=BG, stroke=STROKE, sw=1.25, rx=6.0)
        svg.text(rx + rw / 2.0, rc_y + 22.0, title, size=14.2, bold=True, fill=INK, anchor="middle")
        svg.line(rx + 12.0, rc_y + 30.0, rx + rw - 12.0, rc_y + 30.0, stroke=DIVIDER, sw=0.9)
        ly = rc_y + 47.0
        for line in lines:
            check_fit(line, rw - 14, 12.3, f"arch:dal:{title}:{line}")
            svg.text(rx + rw / 2.0, ly, line, size=12.3, fill=MUTED, anchor="middle")
            ly += 16.5

    # --- Связи Модули <-> SQLite ---
    y_dal_bot = dal_y + dal_h
    db_y, db_h = 540.0, 58.0
    for i, rcx in enumerate(repo_centers):
        svg.arrow([(rcx - 8.0, y_dal_bot), (rcx - 8.0, db_y)], stroke=LINE, sw=1.4, head_size=8.0)
        svg.arrow([(rcx + 8.0, db_y), (rcx + 8.0, y_dal_bot)], stroke=LINE, sw=1.4, head_size=8.0)
    svg.edge_label((repo_centers[0] + repo_centers[1]) / 2.0, (y_dal_bot + db_y) / 2.0 + 4.0, "SQL и транзакции", anchor="middle", bold=False, size=12.5)
    svg.edge_label((repo_centers[2] + repo_centers[3]) / 2.0, (y_dal_bot + db_y) / 2.0 + 4.0, "Строки таблиц", anchor="middle", bold=False, size=12.5)

    # --- Слой 4: Локальная база данных SQLite ---
    db_x, db_w = 42.0, 816.0
    svg.rect(db_x, db_y, db_w, db_h, fill=BG, stroke=STROKE, sw=1.6, rx=8.0)
    db_t = "Локальная база данных SQLite (kassa.db)"
    check_fit(db_t, db_w - 30, 15.0, "arch:db_title", bold=True)
    svg.text(W / 2.0, db_y + 24.0, db_t, size=15.0, bold=True, fill=INK, anchor="middle")
    db_sub = "7 таблиц: жанры, спектакли, залы, показы, пользователи, заказы, билеты"
    check_fit(db_sub, db_w - 30, 12.8, "arch:db_sub")
    svg.text(W / 2.0, db_y + 46.0, db_sub, size=12.8, fill=MUTED, anchor="middle")

    return svg.save("architecture.svg")


# =============================================================================
# 6. UML-диаграмма вариантов использования (по образцу Рисунка Б.1 ПЗ Волкова)
# =============================================================================

def build_use_cases_diagram() -> Path:
    import math

    W, H = 980, 990
    svg = SvgCanvas(W, H, "UML-диаграмма вариантов использования «Театральная касса»")

    # Граница системы (как на Рис. Б.1 ПЗ Волкова)
    bx, by, bw, bh = 160.0, 20.0, 640.0, 950.0
    svg.rect(bx, by, bw, bh, fill=BG, stroke=STROKE, sw=1.7, rx=20.0)
    sys_title = "Мобильное приложение «Театральная касса»"
    check_fit(sys_title, bw - 36, 16.5, "uc:sys_title", bold=True)
    svg.text(bx + bw / 2.0, by + 32.0, sys_title, size=16.5, bold=True, fill=INK, anchor="middle")

    def uc(
        cx: float,
        cy: float,
        rx: float,
        ry: float,
        lines: Sequence[str],
        *,
        size: float = 13.0,
        ctx: str = "uc",
    ) -> tuple[float, float, float, float]:
        svg.ellipse(cx, cy, rx, ry, fill=BG, stroke=STROKE, sw=1.45)
        styled = [(line, size, False, INK) for line in lines]
        gap = 3.2
        total_h = len(lines) * size + gap * max(0, len(lines) - 1)
        cur_y = cy - total_h / 2.0
        for line in lines:
            dy = min(ry - 1.0, abs((cur_y + size / 2.0) - cy) + size * 0.42)
            ratio = max(0.0, 1.0 - (dy / ry) ** 2)
            avail = max(24.0, 2.0 * rx * (ratio ** 0.5) - 14.0)
            check_fit(line, avail, size, f"{ctx}:{line}")
            cur_y += size + gap
        svg.text_lines(cx, cy, styled, line_gap=gap, ctx=ctx)
        return (cx, cy, rx, ry)

    def oval_pt(oval: tuple[float, float, float, float], angle_deg: float) -> tuple[float, float]:
        cx, cy, rx, ry = oval
        rad = math.radians(angle_deg)
        return (cx + rx * math.cos(rad), cy + ry * math.sin(rad))

    # Актёры (2 слева: Гость, Зритель; 2 справа: Кассир, Администратор — 0 пересечений)
    lx = 74.0
    rx_actor = 890.0
    guest_pt = (lx + 24.0, 128.0)
    viewer_pt = (lx + 24.0, 384.0)
    cashier_pt = (rx_actor - 24.0, 526.0)
    admin_pt = (rx_actor - 24.0, 846.0)

    svg.actor(lx, 84.0, "Гость", scale=1.08, sw=1.65, label_size=14.0)
    svg.actor(lx, 340.0, "Зритель", scale=1.08, sw=1.65, label_size=14.0)
    svg.actor(rx_actor, 482.0, "Кассир", scale=1.08, sw=1.65, label_size=14.0)
    svg.actor(rx_actor, 802.0, "Администратор", scale=1.05, sw=1.65, label_size=13.5)

    # Тонкие пунктирные разделители смысловых групп
    for dy in (148.0, 246.0, 492.0, 682.0, 764.0):
        svg.line(bx + 24.0, dy, bx + bw - 24.0, dy, stroke="#DCDCDC", sw=0.95, dash="5 4")

    esw = 1.4
    L_CORR = 180.0
    R_CORR = 780.0
    CX_BOX = bx + bw / 2.0  # 480.0

    # --- 1. Вход и регистрация (Гость) ---
    u_auth = uc(362.0, 102.0, 134.0, 30.0, ["Войти или", "зарегистрироваться"], ctx="uc:auth")
    svg.line(guest_pt[0], guest_pt[1] - 8.0, u_auth[0] - u_auth[2], u_auth[1], stroke=LINE, sw=esw)

    # --- 2. Афиша и схема зала (Гость, Зритель, Кассир) ---
    u_poster = uc(CX_BOX, 196.0, 146.0, 30.0, ["Просмотреть афишу", "и схему зала"], ctx="uc:poster")
    svg.line(guest_pt[0], guest_pt[1] + 8.0, u_poster[0] - u_poster[2], u_poster[1] - 6.0, stroke=LINE, sw=esw)
    svg.polyline([
        (viewer_pt[0], viewer_pt[1] - 12.0),
        (L_CORR, 260.0),
        (L_CORR, 202.0),
        (u_poster[0] - u_poster[2], 202.0),
    ], stroke=LINE, sw=esw)
    svg.polyline([
        (cashier_pt[0], cashier_pt[1] - 18.0),
        (R_CORR, 260.0),
        (R_CORR, 196.0),
        (u_poster[0] + u_poster[2], 196.0),
    ], stroke=LINE, sw=esw)

    # --- 3. Покупка (Зритель) и продажа (Кассир) с общим выбором мест ---
    u_buy = uc(304.0, 294.0, 96.0, 28.0, ["Купить", "билеты"], ctx="uc:buy")
    u_sell = uc(654.0, 294.0, 104.0, 28.0, ["Продать билеты", "в кассе"], ctx="uc:sell")
    u_seats = uc(CX_BOX, 372.0, 86.0, 26.0, ["Выбрать", "места"], ctx="uc:seats")
    u_hist = uc(314.0, 444.0, 114.0, 29.0, ["Просмотреть", "историю покупок"], ctx="uc:hist")
    u_sales = uc(654.0, 444.0, 104.0, 28.0, ["Просмотреть", "продажи"], ctx="uc:sales")

    svg.line(viewer_pt[0], viewer_pt[1] - 4.0, u_buy[0] - u_buy[2], u_buy[1], stroke=LINE, sw=esw)
    svg.line(viewer_pt[0], viewer_pt[1] + 5.0, u_hist[0] - u_hist[2], u_hist[1], stroke=LINE, sw=esw)
    svg.line(cashier_pt[0], cashier_pt[1] - 12.0, u_sell[0] + u_sell[2], u_sell[1], stroke=LINE, sw=esw)
    svg.line(cashier_pt[0], cashier_pt[1] - 4.0, u_sales[0] + u_sales[2], u_sales[1], stroke=LINE, sw=esw)

    # В SVG ось Y направлена вниз: верхние дуги эллипса имеют отрицательные углы (-135°, -45°)
    p_buy = oval_pt(u_buy, 42.0)
    p_seats_l = oval_pt(u_seats, -138.0)
    svg.dashed_uml_arrow(p_buy[0], p_buy[1], p_seats_l[0], p_seats_l[1],
                         "«include»", label_pos=0.44, label_dx=-26.0, label_dy=8.0,
                         sw=1.3, size=9.0, label_size=11.2)
    p_sell = oval_pt(u_sell, 138.0)
    p_seats_r = oval_pt(u_seats, -42.0)
    svg.dashed_uml_arrow(p_sell[0], p_sell[1], p_seats_r[0], p_seats_r[1],
                         "«include»", label_pos=0.44, label_dx=26.0, label_dy=8.0,
                         sw=1.3, size=9.0, label_size=11.2)

    # --- 4. Операции кассира с билетами и загрузка залов ---
    u_admit = uc(314.0, 540.0, 94.0, 27.0, ["Отметить", "проход"], ctx="uc:admit")
    u_refund = uc(314.0, 624.0, 114.0, 29.0, ["Оформить возврат", "до начала"], ctx="uc:refund")
    u_find = uc(644.0, 558.0, 108.0, 28.0, ["Найти билет", "по номеру"], ctx="uc:find")
    u_occ = uc(644.0, 638.0, 112.0, 28.0, ["Просмотреть", "загрузку залов"], ctx="uc:occ")

    svg.line(cashier_pt[0], cashier_pt[1] + 4.0, u_find[0] + u_find[2], u_find[1], stroke=LINE, sw=esw)
    svg.line(cashier_pt[0], cashier_pt[1] + 12.0, u_occ[0] + u_occ[2], u_occ[1], stroke=LINE, sw=esw)

    svg.dashed_uml_arrow(u_admit[0] + u_admit[2], u_admit[1] + 4.0, u_find[0] - u_find[2] + 2.0, u_find[1] - 6.0,
                         "«extend»", label_pos=0.5, label_dy=-12.0, sw=1.3, size=9.0, label_size=11.2)
    svg.dashed_uml_arrow(u_refund[0] + u_refund[2], u_refund[1] - 8.0, u_find[0] - u_find[2] + 2.0, u_find[1] + 8.0,
                         "«extend»", label_pos=0.52, label_dx=6.0, label_dy=15.0, sw=1.3, size=9.0, label_size=11.2)

    # --- 5. Общий профиль (Зритель, Кассир, Администратор) ---
    u_profile = uc(CX_BOX, 722.0, 108.0, 27.0, ["Управлять", "профилем"], ctx="uc:profile")

    svg.polyline([
        (viewer_pt[0], viewer_pt[1] + 14.0),
        (L_CORR, 480.0),
        (L_CORR, 722.0),
        (u_profile[0] - u_profile[2], 722.0),
    ], stroke=LINE, sw=esw)
    svg.polyline([
        (cashier_pt[0], cashier_pt[1] + 20.0),
        (R_CORR, 676.0),
        (R_CORR, 714.0),
        (u_profile[0] + u_profile[2] - 2.0, 714.0),
    ], stroke=LINE, sw=esw)
    svg.polyline([
        (admin_pt[0], admin_pt[1] - 20.0),
        (R_CORR, 760.0),
        (R_CORR, 730.0),
        (u_profile[0] + u_profile[2] - 2.0, 730.0),
    ], stroke=LINE, sw=esw)

    # --- 6. Действия администратора (каталог и кассиры) ---
    u_rep = uc(526.0, 804.0, 166.0, 26.0, ["Управлять жанрами и спектаклями"], ctx="uc:rep")
    u_sch = uc(526.0, 868.0, 156.0, 26.0, ["Управлять залами и показами"], ctx="uc:sch")
    u_staff = uc(526.0, 932.0, 158.0, 26.0, ["Назначать и снимать кассиров"], ctx="uc:staff")

    svg.line(admin_pt[0], admin_pt[1] - 10.0, u_rep[0] + u_rep[2], u_rep[1], stroke=LINE, sw=esw)
    svg.line(admin_pt[0], admin_pt[1], u_sch[0] + u_sch[2], u_sch[1], stroke=LINE, sw=esw)
    svg.line(admin_pt[0], admin_pt[1] + 10.0, u_staff[0] + u_staff[2], u_staff[1], stroke=LINE, sw=esw)

    return svg.save("use-cases.svg")


# =============================================================================
# 7. Концептуальная модель в нотации Чена (по образцу Рисунка Б.2 ПЗ Волкова)
# =============================================================================

def build_chen_er_diagram() -> Path:
    W, H = 1004, 964
    svg = SvgCanvas(W, H, "Концептуальная модель данных «Театральная касса» (нотация Чена)")

    def entity(cx: float, cy: float, w: float, h: float, name: str) -> tuple[float, float, float, float]:
        x, y = cx - w / 2.0, cy - h / 2.0
        svg.rect(x, y, w, h, fill=BG, stroke=STROKE, sw=1.8)
        check_fit(name, w - 16, 14.8, f"chen:ent:{name}", bold=True)
        svg.text(cx, cy + 5.2, name, size=14.8, bold=True, fill=INK, anchor="middle")
        return (x, y, x + w, y + h)

    def attr(
        cx: float,
        cy: float,
        rx: float,
        ry: float,
        attach_pt: tuple[float, float],
        lines_parts: Sequence[Sequence[tuple[str, bool, bool]]],
        *,
        size: float = 12.6,
        ctx: str = "chen_attr",
    ) -> None:
        svg.line(cx, cy, attach_pt[0], attach_pt[1], stroke=LINE, sw=1.2)
        svg.ellipse(cx, cy, rx, ry, fill=BG, stroke=STROKE, sw=1.3)
        gap = 3.0
        total_h = len(lines_parts) * size + gap * max(0, len(lines_parts) - 1)
        cur_y = cy - total_h / 2.0
        for parts in lines_parts:
            dy = min(ry - 1.0, abs((cur_y + size / 2.0) - cy) + size * 0.42)
            ratio = max(0.0, 1.0 - (dy / ry) ** 2)
            avail = max(20.0, 2.0 * rx * (ratio ** 0.5) - 10.0)
            svg.rich_text_center(cx, cur_y + size * 0.80, parts, size=size, fill=INK, ctx=ctx, max_w=avail)
            cur_y += size + gap

    # --- Сущности (крупный шрифт, чистая композиция без пересечений) ---
    LX, MX, RX = 186.0, 444.0, 704.0
    esw = 1.45

    e_genre = entity(LX, 134.0, 148.0, 46.0, "ЖАНР")
    e_play = entity(RX, 134.0, 168.0, 46.0, "СПЕКТАКЛЬ")

    e_hall = entity(LX, 386.0, 148.0, 46.0, "ЗАЛ")
    e_show = entity(RX, 386.0, 168.0, 46.0, "ПОКАЗ")

    e_user = entity(LX, 638.0, 184.0, 46.0, "ПОЛЬЗОВАТЕЛЬ")
    e_order = entity(RX, 638.0, 168.0, 46.0, "ЗАКАЗ")

    e_ticket = entity(RX, 868.0, 168.0, 46.0, "БИЛЕТ")

    # --- Связи с кратностями ---
    # 1. ЖАНР 1 — Классифицирует — 0..N СПЕКТАКЛЬ
    svg.line(e_genre[2], 134.0, MX - 76.0, 134.0, stroke=LINE, sw=esw)
    svg.line(MX + 76.0, 134.0, e_play[0], 134.0, stroke=LINE, sw=esw)
    svg.diamond(MX, 134.0, 76.0, 34.0, [("Классифицирует", 12.2, False, INK)], sw=1.5, ctx="chen:d1")
    svg.edge_label(312.0, 123.0, "1", size=13.2)
    svg.edge_label(570.0, 123.0, "0..N", size=13.2)

    # 2. СПЕКТАКЛЬ 1 — Планируется как — 0..N ПОКАЗ
    svg.line(RX, e_play[3], RX, 260.0 - 34.0, stroke=LINE, sw=esw)
    svg.line(RX, 260.0 + 34.0, RX, e_show[1], stroke=LINE, sw=esw)
    svg.diamond(RX, 260.0, 82.0, 34.0, [("Планируется", 12.2, False, INK), ("как", 12.0, False, INK)], sw=1.5, ctx="chen:d2")
    svg.edge_label(RX + 20.0, 192.0, "1", anchor="start", size=13.2)
    svg.edge_label(RX + 20.0, 332.0, "0..N", anchor="start", size=13.2)

    # 3. ЗАЛ 1 — Принимает — 0..N ПОКАЗ
    svg.line(e_hall[2], 386.0, MX - 70.0, 386.0, stroke=LINE, sw=esw)
    svg.line(MX + 70.0, 386.0, e_show[0], 386.0, stroke=LINE, sw=esw)
    svg.diamond(MX, 386.0, 70.0, 32.0, [("Принимает", 12.5, False, INK)], sw=1.5, ctx="chen:d3")
    svg.edge_label(312.0, 375.0, "1", size=13.2)
    svg.edge_label(570.0, 375.0, "0..N", size=13.2)

    # 4. ПОКАЗ 1 — Оформляется в — 0..N ЗАКАЗ
    svg.line(RX, e_show[3], RX, 512.0 - 34.0, stroke=LINE, sw=esw)
    svg.line(RX, 512.0 + 34.0, RX, e_order[1], stroke=LINE, sw=esw)
    svg.diamond(RX, 512.0, 82.0, 34.0, [("Оформляется", 12.2, False, INK), ("в", 12.0, False, INK)], sw=1.5, ctx="chen:d4")
    svg.edge_label(RX + 20.0, 444.0, "1", anchor="start", size=13.2)
    svg.edge_label(RX + 20.0, 584.0, "0..N", anchor="start", size=13.2)

    # 5. ПОЛЬЗОВАТЕЛЬ 1 — Оформляет — 0..N ЗАКАЗ
    svg.line(e_user[2], 638.0, MX - 70.0, 638.0, stroke=LINE, sw=esw)
    svg.line(MX + 70.0, 638.0, e_order[0], 638.0, stroke=LINE, sw=esw)
    svg.diamond(MX, 638.0, 70.0, 32.0, [("Оформляет", 12.5, False, INK)], sw=1.5, ctx="chen:d5")
    svg.edge_label(326.0, 627.0, "1", size=13.2)
    svg.edge_label(570.0, 627.0, "0..N", size=13.2)

    # 6. ЗАКАЗ 1 — Включает — 1..N БИЛЕТ
    svg.line(RX, e_order[3], RX, 754.0 - 31.0, stroke=LINE, sw=esw)
    svg.line(RX, 754.0 + 31.0, RX, e_ticket[1], stroke=LINE, sw=esw)
    svg.diamond(RX, 754.0, 72.0, 31.0, [("Включает", 12.5, False, INK)], sw=1.5, ctx="chen:d6")
    svg.edge_label(RX + 20.0, 694.0, "1", anchor="start", size=13.2)
    svg.edge_label(RX + 20.0, 816.0, "1..N", anchor="start", size=13.2)

    # 7. ПОЛЬЗОВАТЕЛЬ 0..1 — Обрабатывает (кассир) — 0..N БИЛЕТ
    svg.polyline([(LX, e_user[3]), (LX, 868.0), (MX - 80.0, 868.0)], stroke=LINE, sw=esw)
    svg.line(MX + 80.0, 868.0, e_ticket[0], 868.0, stroke=LINE, sw=esw)
    svg.diamond(MX, 868.0, 80.0, 36.0, [("Обрабатывает", 12.0, False, INK), ("(кассир)", 11.5, False, MUTED)], sw=1.5, ctx="chen:d7")
    svg.edge_label(LX + 22.0, 754.0, "0..1", anchor="start", size=13.2)
    svg.edge_label(572.0, 857.0, "0..N", size=13.2)

    # --- Основные атрибуты предметной области ---
    # ЖАНР
    attr(LX, 50.0, 82.0, 25.0, (LX, e_genre[1]),
         [[("ID", False, True), (", название", False, False)]], ctx="chen:a_genre")

    # СПЕКТАКЛЬ
    attr(RX - 102.0, 48.0, 82.0, 25.0, (RX - 42.0, e_play[1]),
         [[("ID", False, True), (", название", False, False)]], ctx="chen:a_play1")
    attr(RX + 82.0, 48.0, 72.0, 25.0, (RX + 38.0, e_play[1]),
         [[("описание", False, False)]], ctx="chen:a_play2")
    attr(RX + 186.0, 134.0, 78.0, 30.0, (e_play[2], 134.0),
         [[("длительность,", False, False)], [("возраст", False, False)]], ctx="chen:a_play3")

    # ЗАЛ
    attr(LX, 298.0, 82.0, 25.0, (LX, e_hall[1]),
         [[("ID", False, True), (", название", False, False)]], ctx="chen:a_hall1")
    attr(LX, 474.0, 86.0, 29.0, (LX, e_hall[3]),
         [[("ряды,", False, False)], [("места в ряду", False, False)]], ctx="chen:a_hall2")

    # ПОКАЗ
    attr(RX + 184.0, 344.0, 80.0, 29.0, (e_show[2], 376.0),
         [[("ID", False, True), (", дата", False, False)], [("и время", False, False)]], ctx="chen:a_show1")
    attr(RX + 184.0, 428.0, 78.0, 25.0, (e_show[2], 396.0),
         [[("цена билета", False, False)]], ctx="chen:a_show2")

    # ПОЛЬЗОВАТЕЛЬ
    attr(LX - 74.0, 554.0, 74.0, 25.0, (LX - 34.0, e_user[1]),
         [[("ID", False, True), (", логин", False, False)]], ctx="chen:a_user1")
    attr(LX + 86.0, 554.0, 72.0, 25.0, (LX + 38.0, e_user[1]),
         [[("имя, роль", False, False)]], ctx="chen:a_user2")

    # ЗАКАЗ
    attr(RX + 184.0, 594.0, 82.0, 29.0, (e_order[2], 628.0),
         [[("ID", False, True), (", дата", False, False)], [("оформления", False, False)]], ctx="chen:a_order1")
    attr(RX + 184.0, 680.0, 82.0, 29.0, (e_order[2], 648.0),
         [[("роль", False, False)], [("оформления", False, False)]], ctx="chen:a_order2")

    # БИЛЕТ
    attr(RX + 184.0, 824.0, 80.0, 29.0, (e_ticket[2], 858.0),
         [[("ID", False, True), (", место,", False, False)], [("цена", False, False)]], ctx="chen:a_tkt1")
    attr(RX + 184.0, 912.0, 86.0, 30.0, (e_ticket[2], 878.0),
         [[("статус, время", False, False)], [("обработки", False, False)]], ctx="chen:a_tkt2")

    return svg.save("chen-er.svg")


# =============================================================================
# 8. Комплект горизонтальных диаграмм для слайдов презентации 16:9 (проектор)
#    Сохраняют полный смысл основных схем, без растяжения, с крупным шрифтом
# =============================================================================

def build_architecture_slide() -> Path:
    W, H = 1480, 740
    svg = SvgCanvas(W, H, "Архитектура приложения «Театральная касса» (слайд 16:9)")

    app_x, app_y, app_w, app_h = 24.0, 18.0, 1432.0, 704.0
    svg.rect(app_x, app_y, app_w, app_h, fill=BG, stroke=STROKE, sw=2.4, rx=14.0)
    app_title = "Автономное Android-приложение «Театральная касса»"
    check_fit(app_title, app_w - 40, 23.0, "s_arch:app_title", bold=True)
    svg.text(W / 2.0, app_y + 38.0, app_title, size=23.0, bold=True, fill=INK, anchor="middle")

    # Слой 1: Интерфейс пользователя (Jetpack Compose)
    ui_x, ui_y, ui_w, ui_h = 54.0, 74.0, 1372.0, 158.0
    svg.rect(ui_x, ui_y, ui_w, ui_h, fill=BG, stroke=STROKE, sw=2.0, rx=10.0)
    svg.text(W / 2.0, ui_y + 30.0, "Интерфейс пользователя (Jetpack Compose)", size=20.0, bold=True, fill=INK, anchor="middle")

    card_y, card_h = ui_y + 44.0, 98.0
    ui_cards = [
        (78.0, 424.0, "Экраны гостя и зрителя", ["Афиша, схема зала,", "мои билеты, кабинет"]),
        (528.0, 424.0, "Экран кассира", ["Продажа, поиск билета,", "проход, возврат, залы"]),
        (978.0, 424.0, "Экраны администратора", ["Жанры, спектакли, показы,", "залы и роли кассиров"]),
    ]
    for cx, cw, title, lines in ui_cards:
        svg.rect(cx, card_y, cw, card_h, fill=BG, stroke=STROKE, sw=1.8, rx=8.0)
        check_fit(title, cw - 20, 18.5, f"s_arch:ui:{title}", bold=True)
        svg.text(cx + cw / 2.0, card_y + 28.0, title, size=18.5, bold=True, fill=INK, anchor="middle")
        svg.line(cx + 16.0, card_y + 39.0, cx + cw - 16.0, card_y + 39.0, stroke=DIVIDER, sw=1.2)
        ly = card_y + 64.0
        for line in lines:
            check_fit(line, cw - 20, 17.0, f"s_arch:ui_l:{line}")
            svg.text(cx + cw / 2.0, ly, line, size=17.0, fill=MUTED, anchor="middle")
            ly += 22.0

    # Связи UI <-> BookingViewModel
    y_ui_bot = ui_y + ui_h
    vm_y, vm_h = 286.0, 86.0
    svg.arrow([(580.0, y_ui_bot), (580.0, vm_y)], stroke=LINE, sw=2.2, head_size=11.0)
    svg.edge_label(562.0, (y_ui_bot + vm_y) / 2.0 + 6.0, "Действия пользователя", anchor="end", bold=False, size=17.5)

    svg.arrow([(900.0, vm_y), (900.0, y_ui_bot)], stroke=LINE, sw=2.2, head_size=11.0)
    svg.edge_label(918.0, (y_ui_bot + vm_y) / 2.0 + 6.0, "Состояние экранов", anchor="start", bold=False, size=17.5)

    # Слой 2: BookingViewModel
    vm_x, vm_w = 180.0, 1120.0
    svg.rect(vm_x, vm_y, vm_w, vm_h, fill=BG, stroke=STROKE, sw=2.0, rx=10.0)
    svg.text(W / 2.0, vm_y + 33.0, "BookingViewModel", size=20.5, bold=True, fill=INK, anchor="middle")
    svg.line(vm_x + 32.0, vm_y + 44.0, vm_x + vm_w - 32.0, vm_y + 44.0, stroke=DIVIDER, sw=1.2)
    vm_sub = "Состояние экранов, навигация по ролям, фоновая работа с БД"
    check_fit(vm_sub, vm_w - 40, 17.5, "s_arch:vm_sub")
    svg.text(W / 2.0, vm_y + 70.0, vm_sub, size=17.5, fill=MUTED, anchor="middle")

    # Связь BookingViewModel <-> Модули предметной области
    y_vm_bot = vm_y + vm_h
    bus_y = 412.0
    dal_y, dal_h = 446.0, 140.0
    dal_x, dal_w = 54.0, 1372.0

    svg.arrow([(W / 2.0, bus_y), (W / 2.0, y_vm_bot)], stroke=LINE, sw=2.2, head_size=11.0)
    svg.edge_label(W / 2.0 - 20.0, (y_vm_bot + bus_y) / 2.0 + 5.5, "Запросы сценариев", anchor="end", bold=False, size=17.5)
    svg.edge_label(W / 2.0 + 20.0, (y_vm_bot + bus_y) / 2.0 + 5.5, "Данные и результаты", anchor="start", bold=False, size=17.5)

    repo_specs = [
        (78.0, 314.0, "BoxOffice", ["Афиша, заказы", "и история"]),
        (416.0, 314.0, "Accounts", ["Вход, регистрация", "и роли"]),
        (754.0, 314.0, "Catalog", ["Жанры, спектакли,", "залы, расписание"]),
        (1092.0, 314.0, "TicketDesk", ["Проверка, возврат", "и загрузка залов"]),
    ]
    repo_centers = [rx + rw / 2.0 for rx, rw, _, _ in repo_specs]

    svg.rect(dal_x, dal_y, dal_w, dal_h, fill=BG, stroke=STROKE, sw=2.0, rx=10.0)
    svg.text(W / 2.0, dal_y + 29.0, "Модули предметной области и доступа к данным", size=20.0, bold=True, fill=INK, anchor="middle")

    svg.line(repo_centers[0], bus_y, repo_centers[-1], bus_y, stroke=LINE, sw=2.2)
    for rcx in repo_centers:
        svg.arrow([(rcx, bus_y), (rcx, dal_y)], stroke=LINE, sw=2.1, head_size=10.5)

    rc_y, rc_h = dal_y + 42.0, 84.0
    for rx, rw, title, lines in repo_specs:
        svg.rect(rx, rc_y, rw, rc_h, fill=BG, stroke=STROKE, sw=1.8, rx=8.0)
        svg.text(rx + rw / 2.0, rc_y + 27.0, title, size=19.0, bold=True, fill=INK, anchor="middle")
        svg.line(rx + 16.0, rc_y + 37.0, rx + rw - 16.0, rc_y + 37.0, stroke=DIVIDER, sw=1.15)
        ly = rc_y + 58.0
        for line in lines:
            check_fit(line, rw - 18, 16.5, f"s_arch:dal:{title}:{line}")
            svg.text(rx + rw / 2.0, ly, line, size=16.5, fill=MUTED, anchor="middle")
            ly += 20.0

    # Связи Модули <-> SQLite
    y_dal_bot = dal_y + dal_h
    db_y, db_h = 634.0, 72.0
    for rcx in repo_centers:
        svg.arrow([(rcx - 10.0, y_dal_bot), (rcx - 10.0, db_y)], stroke=LINE, sw=2.0, head_size=10.0)
        svg.arrow([(rcx + 10.0, db_y), (rcx + 10.0, y_dal_bot)], stroke=LINE, sw=2.0, head_size=10.0)
    svg.edge_label((repo_centers[0] + repo_centers[1]) / 2.0, (y_dal_bot + db_y) / 2.0 + 5.5, "SQL и транзакции", anchor="middle", bold=False, size=17.0)
    svg.edge_label((repo_centers[2] + repo_centers[3]) / 2.0, (y_dal_bot + db_y) / 2.0 + 5.5, "Строки таблиц", anchor="middle", bold=False, size=17.0)

    # Слой 4: SQLite
    db_x, db_w = 54.0, 1372.0
    svg.rect(db_x, db_y, db_w, db_h, fill=BG, stroke=STROKE, sw=2.2, rx=10.0)
    svg.text(W / 2.0, db_y + 30.0, "Локальная база данных SQLite (kassa.db)", size=20.0, bold=True, fill=INK, anchor="middle")
    db_sub = "7 таблиц: жанры, спектакли, залы, показы, пользователи, заказы, билеты"
    check_fit(db_sub, db_w - 40, 17.5, "s_arch:db_sub")
    svg.text(W / 2.0, db_y + 57.0, db_sub, size=17.5, fill=MUTED, anchor="middle")

    return svg.save("slides/architecture.svg")


def build_use_cases_slide() -> Path:
    import math

    W, H = 1616, 780
    svg = SvgCanvas(W, H, "UML-диаграмма вариантов использования (слайд 16:9)")

    # Граница системы
    bx, by, bw, bh = 166.0, 18.0, 1228.0, 744.0
    svg.rect(bx, by, bw, bh, fill=BG, stroke=STROKE, sw=2.3, rx=22.0)
    sys_title = "Мобильное приложение «Театральная касса»"
    svg.text(bx + bw / 2.0, by + 35.0, sys_title, size=22.0, bold=True, fill=INK, anchor="middle")

    def uc(
        cx: float,
        cy: float,
        rx: float,
        ry: float,
        lines: Sequence[str],
        *,
        size: float = 16.2,
        ctx: str = "s_uc",
    ) -> tuple[float, float, float, float]:
        svg.ellipse(cx, cy, rx, ry, fill=BG, stroke=STROKE, sw=1.9)
        styled = [(line, size, False, INK) for line in lines]
        gap = 3.5
        total_h = len(lines) * size + gap * max(0, len(lines) - 1)
        cur_y = cy - total_h / 2.0
        for line in lines:
            dy = min(ry - 1.0, abs((cur_y + size / 2.0) - cy) + size * 0.42)
            ratio = max(0.0, 1.0 - (dy / ry) ** 2)
            avail = max(24.0, 2.0 * rx * (ratio ** 0.5) - 16.0)
            check_fit(line, avail, size, f"{ctx}:{line}")
            cur_y += size + gap
        svg.text_lines(cx, cy, styled, line_gap=gap, ctx=ctx)
        return (cx, cy, rx, ry)

    def oval_pt(oval: tuple[float, float, float, float], angle_deg: float) -> tuple[float, float]:
        cx, cy, rx, ry = oval
        rad = math.radians(angle_deg)
        return (cx + rx * math.cos(rad), cy + ry * math.sin(rad))

    # Актёры (крупные, высококонтрастные для проектора)
    lx = 74.0
    rx_actor = 1510.0
    guest_pt = (lx + 28.0, 152.0)
    viewer_pt = (lx + 28.0, 422.0)
    cashier_pt = (rx_actor - 28.0, 286.0)
    admin_pt = (rx_actor - 28.0, 622.0)

    svg.actor(lx, 102.0, "Гость", scale=1.24, sw=2.2, label_size=18.0)
    svg.actor(lx, 372.0, "Зритель", scale=1.24, sw=2.2, label_size=18.0)
    svg.actor(rx_actor, 236.0, "Кассир", scale=1.24, sw=2.2, label_size=18.0)
    svg.actor(rx_actor, 572.0, "Администратор", scale=1.18, sw=2.2, label_size=16.5)

    # Тонкий разделитель верхней рабочей области и нижней зоны профиля/администрирования
    svg.line(bx + 26.0, 526.0, bx + bw - 26.0, 526.0, stroke="#D8D8D8", sw=1.2, dash="6 5")

    esw = 1.9
    L_CORR = 192.0
    R_CORR = 1364.0

    # --- Левый столбец (x=378): Гость и Зритель ---
    u_auth = uc(378.0, 118.0, 154.0, 34.0, ["Войти или", "зарегистрироваться"], ctx="s_uc:auth")
    u_poster = uc(378.0, 224.0, 158.0, 34.0, ["Просмотреть афишу", "и схему зала"], ctx="s_uc:poster")
    u_buy = uc(378.0, 338.0, 128.0, 31.0, ["Купить", "билеты"], ctx="s_uc:buy")
    u_hist = uc(378.0, 444.0, 148.0, 34.0, ["Просмотреть", "историю покупок"], ctx="s_uc:hist")

    # --- Средний столбец (x=760): общие включения/расширения ---
    u_seats = uc(760.0, 338.0, 112.0, 30.0, ["Выбрать", "места"], ctx="s_uc:seats")
    u_admit = uc(760.0, 418.0, 118.0, 29.0, ["Отметить", "проход"], ctx="s_uc:admit")
    u_refund = uc(760.0, 490.0, 140.0, 30.0, ["Оформить возврат", "до начала"], ctx="s_uc:refund")

    # --- Правый столбец (x=1174): Кассир ---
    u_sales = uc(1174.0, 146.0, 134.0, 31.0, ["Просмотреть", "продажи"], ctx="s_uc:sales")
    u_occ = uc(1174.0, 236.0, 144.0, 32.0, ["Просмотреть", "загрузку залов"], ctx="s_uc:occ")
    u_sell = uc(1174.0, 338.0, 144.0, 32.0, ["Продать билеты", "в кассе"], ctx="s_uc:sell")
    u_find = uc(1174.0, 452.0, 140.0, 33.0, ["Найти билет", "по номеру"], ctx="s_uc:find")

    # --- Нижняя зона (y=560..716): Профиль и Администратор ---
    u_profile = uc(378.0, 626.0, 134.0, 32.0, ["Управлять", "профилем"], ctx="s_uc:profile")
    u_rep = uc(1090.0, 578.0, 212.0, 28.0, ["Управлять жанрами и спектаклями"], ctx="s_uc:rep")
    u_sch = uc(1090.0, 642.0, 200.0, 28.0, ["Управлять залами и показами"], ctx="s_uc:sch")
    u_staff = uc(1090.0, 706.0, 202.0, 28.0, ["Назначать и снимать кассиров"], ctx="s_uc:staff")

    # --- Связи Гостя (0 пересечений) ---
    svg.line(guest_pt[0], guest_pt[1] - 8.0, u_auth[0] - u_auth[2], u_auth[1], stroke=LINE, sw=esw)
    svg.line(guest_pt[0], guest_pt[1] + 8.0, u_poster[0] - u_poster[2], u_poster[1], stroke=LINE, sw=esw)

    # --- Связи Зрителя (0 пересечений) ---
    svg.polyline([
        (viewer_pt[0], viewer_pt[1] - 14.0),
        (L_CORR, 286.0),
        (L_CORR, 232.0),
        (u_poster[0] - u_poster[2], 232.0),
    ], stroke=LINE, sw=esw)
    svg.line(viewer_pt[0], viewer_pt[1] - 4.0, u_buy[0] - u_buy[2], u_buy[1], stroke=LINE, sw=esw)
    svg.line(viewer_pt[0], viewer_pt[1] + 6.0, u_hist[0] - u_hist[2], u_hist[1], stroke=LINE, sw=esw)
    svg.polyline([
        (viewer_pt[0], viewer_pt[1] + 16.0),
        (L_CORR, 520.0),
        (L_CORR, 626.0),
        (u_profile[0] - u_profile[2], 626.0),
    ], stroke=LINE, sw=esw)

    # --- Связи Кассира (0 пересечений) ---
    # Кассир -> Афиша по верхнему свободному коридору y=76
    svg.polyline([
        (cashier_pt[0], cashier_pt[1] - 24.0),
        (R_CORR, 76.0),
        (600.0, 76.0),
        (600.0, 224.0),
        (u_poster[0] + u_poster[2], 224.0),
    ], stroke=LINE, sw=esw)
    svg.line(cashier_pt[0], cashier_pt[1] - 14.0, u_sales[0] + u_sales[2], u_sales[1], stroke=LINE, sw=esw)
    svg.line(cashier_pt[0], cashier_pt[1] - 4.0, u_occ[0] + u_occ[2], u_occ[1], stroke=LINE, sw=esw)
    svg.line(cashier_pt[0], cashier_pt[1] + 6.0, u_sell[0] + u_sell[2], u_sell[1], stroke=LINE, sw=esw)
    svg.line(cashier_pt[0], cashier_pt[1] + 16.0, u_find[0] + u_find[2], u_find[1], stroke=LINE, sw=esw)
    # Кассир -> Профиль по горизонтальному коридору y=536 (под кассой, над админкой)
    svg.polyline([
        (cashier_pt[0], cashier_pt[1] + 24.0),
        (R_CORR, 536.0),
        (560.0, 536.0),
        (560.0, 616.0),
        (u_profile[0] + u_profile[2] - 2.0, 616.0),
    ], stroke=LINE, sw=esw)

    # --- Связи Администратора (0 пересечений) ---
    svg.line(admin_pt[0], admin_pt[1] - 12.0, u_rep[0] + u_rep[2], u_rep[1], stroke=LINE, sw=esw)
    svg.line(admin_pt[0], admin_pt[1], u_sch[0] + u_sch[2], u_sch[1], stroke=LINE, sw=esw)
    svg.line(admin_pt[0], admin_pt[1] + 12.0, u_staff[0] + u_staff[2], u_staff[1], stroke=LINE, sw=esw)
    # Администратор -> Профиль по нижнему свободному коридору y=746 (без пересечений и без касания подписи актёра)
    svg.polyline([
        (admin_pt[0], admin_pt[1] + 18.0),
        (1408.0, 682.0),
        (R_CORR, 746.0),
        (378.0, 746.0),
        (378.0, u_profile[1] + u_profile[3]),
    ], stroke=LINE, sw=esw)

    # --- UML зависимости <<include>> и <<extend>> ---
    svg.dashed_uml_arrow(u_buy[0] + u_buy[2], u_buy[1], u_seats[0] - u_seats[2], u_seats[1],
                         "«include»", label_pos=0.5, label_dy=-14.0, sw=1.7, size=10.5, label_size=14.2)
    svg.dashed_uml_arrow(u_sell[0] - u_sell[2], u_sell[1], u_seats[0] + u_seats[2], u_seats[1],
                         "«include»", label_pos=0.5, label_dy=-14.0, sw=1.7, size=10.5, label_size=14.2)
    svg.dashed_uml_arrow(u_admit[0] + u_admit[2], u_admit[1] + 4.0, u_find[0] - u_find[2] + 2.0, u_find[1] - 8.0,
                         "«extend»", label_pos=0.5, label_dy=-14.0, sw=1.7, size=10.5, label_size=14.2)
    svg.dashed_uml_arrow(u_refund[0] + u_refund[2], u_refund[1] - 8.0, u_find[0] - u_find[2] + 2.0, u_find[1] + 10.0,
                         "«extend»", label_pos=0.5, label_dy=18.0, sw=1.7, size=10.5, label_size=14.2)

    return svg.save("slides/use-cases.svg")


def build_chen_er_slide() -> Path:
    W, H = 1560, 780
    svg = SvgCanvas(W, H, "Концептуальная модель данных в нотации Чена (слайд 16:9)")

    def entity(cx: float, cy: float, w: float, h: float, name: str) -> tuple[float, float, float, float]:
        x, y = cx - w / 2.0, cy - h / 2.0
        svg.rect(x, y, w, h, fill=BG, stroke=STROKE, sw=2.3)
        check_fit(name, w - 18, 18.0, f"s_chen:ent:{name}", bold=True)
        svg.text(cx, cy + 6.5, name, size=18.0, bold=True, fill=INK, anchor="middle")
        return (x, y, x + w, y + h)

    def attr(
        cx: float,
        cy: float,
        rx: float,
        ry: float,
        attach_pt: tuple[float, float],
        lines_parts: Sequence[Sequence[tuple[str, bool, bool]]],
        *,
        size: float = 15.2,
        ctx: str = "s_chen_attr",
    ) -> None:
        svg.line(cx, cy, attach_pt[0], attach_pt[1], stroke=LINE, sw=1.6)
        svg.ellipse(cx, cy, rx, ry, fill=BG, stroke=STROKE, sw=1.7)
        gap = 3.5
        total_h = len(lines_parts) * size + gap * max(0, len(lines_parts) - 1)
        cur_y = cy - total_h / 2.0
        for parts in lines_parts:
            dy = min(ry - 1.0, abs((cur_y + size / 2.0) - cy) + size * 0.42)
            ratio = max(0.0, 1.0 - (dy / ry) ** 2)
            avail = max(24.0, 2.0 * rx * (ratio ** 0.5) - 12.0)
            svg.rich_text_center(cx, cur_y + size * 0.80, parts, size=size, fill=INK, ctx=ctx, max_w=avail)
            cur_y += size + gap

    esw = 2.0
    Y_TOP = 196.0
    Y_BOT = 532.0

    # Верхний ряд (Репертуар и расписание): ЖАНР — СПЕКТАКЛЬ — ПОКАЗ — ЗАЛ
    e_genre = entity(118.0, Y_TOP, 152.0, 54.0, "ЖАНР")
    e_play = entity(552.0, Y_TOP, 186.0, 54.0, "СПЕКТАКЛЬ")
    e_show = entity(1008.0, Y_TOP, 162.0, 54.0, "ПОКАЗ")
    e_hall = entity(1432.0, Y_TOP, 148.0, 54.0, "ЗАЛ")

    # Нижний ряд (Продажи и билеты): ПОЛЬЗОВАТЕЛЬ — ЗАКАЗ — БИЛЕТ
    e_user = entity(224.0, Y_BOT, 214.0, 54.0, "ПОЛЬЗОВАТЕЛЬ")
    e_order = entity(1008.0, Y_BOT, 162.0, 54.0, "ЗАКАЗ")
    e_ticket = entity(1418.0, Y_BOT, 162.0, 54.0, "БИЛЕТ")

    # --- 7 связей с кратностями (0 пересечений) ---
    # 1. ЖАНР 1 — Классифицирует — 0..N СПЕКТАКЛЬ
    d1x = 326.0
    svg.line(e_genre[2], Y_TOP, d1x - 86.0, Y_TOP, stroke=LINE, sw=esw)
    svg.line(d1x + 86.0, Y_TOP, e_play[0], Y_TOP, stroke=LINE, sw=esw)
    svg.diamond(d1x, Y_TOP, 86.0, 38.0, [("Классифицирует", 14.5, False, INK)], sw=2.0, ctx="s_chen:d1")
    svg.edge_label(218.0, Y_TOP - 14.0, "1", size=16.0)
    svg.edge_label(435.0, Y_TOP - 14.0, "0..N", size=16.0)

    # 2. СПЕКТАКЛЬ 1 — Планируется как — 0..N ПОКАЗ
    d2x = 786.0
    svg.line(e_play[2], Y_TOP, d2x - 86.0, Y_TOP, stroke=LINE, sw=esw)
    svg.line(d2x + 86.0, Y_TOP, e_show[0], Y_TOP, stroke=LINE, sw=esw)
    svg.diamond(d2x, Y_TOP, 86.0, 40.0, [("Планируется", 14.5, False, INK), ("как", 14.0, False, INK)], sw=2.0, ctx="s_chen:d2")
    svg.edge_label(672.0, Y_TOP - 14.0, "1", size=16.0)
    svg.edge_label(898.0, Y_TOP - 14.0, "0..N", size=16.0)

    # 3. ПОКАЗ 0..N — Принимает — 1 ЗАЛ
    d3x = 1224.0
    svg.line(e_show[2], Y_TOP, d3x - 76.0, Y_TOP, stroke=LINE, sw=esw)
    svg.line(d3x + 76.0, Y_TOP, e_hall[0], Y_TOP, stroke=LINE, sw=esw)
    svg.diamond(d3x, Y_TOP, 76.0, 36.0, [("Принимает", 15.0, False, INK)], sw=2.0, ctx="s_chen:d3")
    svg.edge_label(1118.0, Y_TOP - 14.0, "0..N", size=16.0)
    svg.edge_label(1330.0, Y_TOP - 14.0, "1", size=16.0)

    # 4. ПОКАЗ 1 — Оформляется в — 0..N ЗАКАЗ (вертикаль)
    d4y = 356.0
    svg.line(1008.0, e_show[3], 1008.0, d4y - 40.0, stroke=LINE, sw=esw)
    svg.line(1008.0, d4y + 40.0, 1008.0, e_order[1], stroke=LINE, sw=esw)
    svg.diamond(1008.0, d4y, 92.0, 40.0, [("Оформляется", 14.5, False, INK), ("в", 14.0, False, INK)], sw=2.0, ctx="s_chen:d4")
    svg.edge_label(1028.0, 276.0, "1", anchor="start", size=16.0)
    svg.edge_label(1028.0, 488.0, "0..N", anchor="start", size=16.0)

    # 5. ПОЛЬЗОВАТЕЛЬ 1 — Оформляет — 0..N ЗАКАЗ
    d5x = 626.0
    svg.line(e_user[2], Y_BOT, d5x - 80.0, Y_BOT, stroke=LINE, sw=esw)
    svg.line(d5x + 80.0, Y_BOT, e_order[0], Y_BOT, stroke=LINE, sw=esw)
    svg.diamond(d5x, Y_BOT, 80.0, 36.0, [("Оформляет", 15.0, False, INK)], sw=2.0, ctx="s_chen:d5")
    svg.edge_label(432.0, Y_BOT - 14.0, "1", size=16.0)
    svg.edge_label(816.0, Y_BOT - 14.0, "0..N", size=16.0)

    # 6. ЗАКАЗ 1 — Включает — 1..N БИЛЕТ
    d6x = 1213.0
    svg.line(e_order[2], Y_BOT, d6x - 74.0, Y_BOT, stroke=LINE, sw=esw)
    svg.line(d6x + 74.0, Y_BOT, e_ticket[0], Y_BOT, stroke=LINE, sw=esw)
    svg.diamond(d6x, Y_BOT, 74.0, 36.0, [("Включает", 15.0, False, INK)], sw=2.0, ctx="s_chen:d6")
    svg.edge_label(1114.0, Y_BOT - 14.0, "1", size=16.0)
    svg.edge_label(1312.0, Y_BOT - 14.0, "1..N", size=16.0)

    # 7. ПОЛЬЗОВАТЕЛЬ 0..1 — Обрабатывает (кассир) — 0..N БИЛЕТ (нижняя трасса y=684, вход в левую часть БИЛЕТ)
    d7x, d7y = 824.0, 684.0
    tkt_link_x = 1368.0
    svg.polyline([(224.0, e_user[3]), (224.0, d7y), (d7x - 94.0, d7y)], stroke=LINE, sw=esw)
    svg.polyline([(d7x + 94.0, d7y), (tkt_link_x, d7y), (tkt_link_x, e_ticket[3])], stroke=LINE, sw=esw)
    svg.diamond(d7x, d7y, 94.0, 42.0, [("Обрабатывает", 14.5, False, INK), ("(кассир)", 14.0, False, MUTED)], sw=2.0, ctx="s_chen:d7")
    svg.edge_label(244.0, 626.0, "0..1", anchor="start", size=16.0)
    svg.edge_label(tkt_link_x - 16.0, 626.0, "0..N", anchor="end", size=16.0)

    # --- Атрибуты (разведены в свободные зоны без единого пересечения) ---
    # ЖАНР
    attr(118.0, 82.0, 96.0, 30.0, (118.0, e_genre[1]),
         [[("ID", False, True), (", название", False, False)]], ctx="s_chen:a_genre")

    # СПЕКТАКЛЬ
    attr(456.0, 74.0, 96.0, 30.0, (510.0, e_play[1]),
         [[("ID", False, True), (", название", False, False)]], ctx="s_chen:a_play1")
    attr(654.0, 74.0, 86.0, 29.0, (596.0, e_play[1]),
         [[("описание", False, False)]], ctx="s_chen:a_play2")
    attr(552.0, 314.0, 98.0, 35.0, (552.0, e_play[3]),
         [[("длительность,", False, False)], [("возраст", False, False)]], ctx="s_chen:a_play3")

    # ПОКАЗ
    attr(914.0, 74.0, 96.0, 34.0, (974.0, e_show[1]),
         [[("ID", False, True), (", дата", False, False)], [("и время", False, False)]], ctx="s_chen:a_show1")
    attr(1112.0, 74.0, 92.0, 30.0, (1046.0, e_show[1]),
         [[("цена билета", False, False)]], ctx="s_chen:a_show2")

    # ЗАЛ
    attr(1432.0, 78.0, 96.0, 30.0, (1432.0, e_hall[1]),
         [[("ID", False, True), (", название", False, False)]], ctx="s_chen:a_hall1")
    attr(1432.0, 314.0, 98.0, 35.0, (1432.0, e_hall[3]),
         [[("ряды,", False, False)], [("места в ряду", False, False)]], ctx="s_chen:a_hall2")

    # ПОЛЬЗОВАТЕЛЬ
    attr(126.0, 422.0, 88.0, 30.0, (184.0, e_user[1]),
         [[("ID", False, True), (", логин", False, False)]], ctx="s_chen:a_user1")
    attr(320.0, 422.0, 88.0, 30.0, (268.0, e_user[1]),
         [[("имя, роль", False, False)]], ctx="s_chen:a_user2")

    # ЗАКАЗ (разведены слева и справа, без перекрытия с «0..N» на y=488)
    attr(832.0, 424.0, 96.0, 33.0, (952.0, e_order[1]),
         [[("ID", False, True), (", дата", False, False)], [("оформления", False, False)]], ctx="s_chen:a_order1")
    attr(1148.0, 424.0, 88.0, 33.0, (1054.0, e_order[1]),
         [[("роль", False, False)], [("оформления", False, False)]], ctx="s_chen:a_order2")

    # БИЛЕТ (правый нижний атрибут висит правее вертикали связи, 0 пересечений)
    attr(1364.0, 424.0, 90.0, 33.0, (1402.0, e_ticket[1]),
         [[("ID", False, True), (", место,", False, False)], [("цена", False, False)]], ctx="s_chen:a_tkt1")
    attr(1460.0, 694.0, 90.0, 34.0, (1460.0, e_ticket[3]),
         [[("статус, время", False, False)], [("обработки", False, False)]], ctx="s_chen:a_tkt2")

    return svg.save("slides/chen-er.svg")


def build_er_slide() -> Path:
    W, H = 1600, 780
    svg = SvgCanvas(W, H, "Физическая ER-модель SQLite kassa.db v5 (слайд 16:9)")

    HDR_H = 38.0
    ROW_H = 29.0
    PAD_B = 10.0

    # 3 колонки таблиц — горизонтальная 16:9 компоновка, 0 пересечений
    C1X, C1W = 28.0, 458.0    # genres, plays
    C2X, C2W = 548.0, 480.0   # users, shows, halls
    C3X, C3W = 1094.0, 462.0  # orders, tickets

    def draw_table(
        x: float,
        y: float,
        w: float,
        name: str,
        columns: Sequence[tuple[str, str, str]],
    ) -> dict[str, object]:
        body_h = len(columns) * ROW_H + PAD_B
        total_h = HDR_H + body_h

        svg.rect(x, y, w, total_h, fill=BG, stroke=STROKE, sw=1.9)
        svg.rect(x, y, w, HDR_H, fill=HDR_BG, stroke=STROKE, sw=1.9)
        check_fit(name, w - 24, 17.0, f"s_er:{name}", bold=True)
        svg.text(x + w / 2, y + 25.5, name, size=17.0, bold=True, fill=INK, anchor="middle")

        row_centers: dict[str, float] = {}
        for idx, (col, dtype, tags) in enumerate(columns):
            ry = y + HDR_H + idx * ROW_H + 20.5
            row_centers[col] = y + HDR_H + idx * ROW_H + ROW_H / 2.0
            left_x = x + 13.0
            svg.text(left_x, ry, col, size=14.2, bold=True, fill=INK, anchor="start")
            cur_x = left_x + measure(col, 14.2, bold=True) + 4.5
            type_str = f": {dtype}"
            svg.text(cur_x, ry, type_str, size=13.2, bold=False, fill=INK, anchor="start")
            cur_x += measure(type_str, 13.2, bold=False)
            if tags:
                cur_x += 6.0
                svg.text(cur_x, ry, tags, size=12.6, bold=True, fill=INK, anchor="start")
                cur_x += measure(tags, 12.6, bold=True)
            if cur_x > x + w - 10.0:
                WARNINGS.append(
                    f"[s_er:{name}.{col}] переполнение строки ({cur_x - x:.1f}px > {w - 10.0:.1f}px)"
                )

        return {
            "x": x,
            "y": y,
            "w": w,
            "h": total_h,
            "right": x + w,
            "bottom": y + total_h,
            "rows": row_centers,
        }

    # Колонка 1: genres -> plays
    t_genres = draw_table(
        C1X, 54, C1W, "genres",
        [
            ("id", "INTEGER", "PK · AI"),
            ("name", "TEXT", "NN · UQ · CHECK(trim > 0)"),
        ],
    )
    t_plays = draw_table(
        C1X, 232, C1W, "plays",
        [
            ("id", "INTEGER", "PK · AI"),
            ("title", "TEXT", "NN · CHECK(trim > 0)"),
            ("description", "TEXT", "NN"),
            ("genre_id", "INTEGER", "FK · NN"),
            ("duration", "INTEGER", "NN · DEF 120"),
            ("age", "INTEGER", "NN · DEF 0"),
        ],
    )

    # Колонка 2: users, shows, halls
    t_users = draw_table(
        C2X, 54, C2W, "users",
        [
            ("id", "INTEGER", "PK · AI"),
            ("login", "TEXT", "NN · UQ · CHECK(trim > 0)"),
            ("name", "TEXT", "NN · CHECK(trim > 0)"),
            ("role", "TEXT", "NN · CHECK(VIEWER|ADMIN|CASHIER)"),
            ("password_salt", "TEXT", "NN · DEF ''"),
            ("password_hash", "TEXT", "NN · DEF ''"),
        ],
    )
    t_shows = draw_table(
        C2X, 322, C2W, "shows",
        [
            ("id", "INTEGER", "PK · AI"),
            ("play_id", "INTEGER", "FK · NN"),
            ("hall_id", "INTEGER", "FK · NN"),
            ("starts_at", "INTEGER", "NN"),
            ("price", "INTEGER", "NN · CHECK(> 0)"),
        ],
    )
    t_halls = draw_table(
        C2X, 588, C2W, "halls",
        [
            ("id", "INTEGER", "PK · AI"),
            ("name", "TEXT", "NN · UQ · CHECK(trim > 0)"),
            ("rows", "INTEGER", "NN · CHECK(1..20)"),
            ("seats_per_row", "INTEGER", "NN · CHECK(1..12)"),
        ],
    )

    # Колонка 3: orders -> tickets
    t_orders = draw_table(
        C3X, 54, C3W, "orders",
        [
            ("id", "INTEGER", "PK · AI"),
            ("user_id", "INTEGER", "FK · NN"),
            ("show_id", "INTEGER", "FK · NN"),
            ("created_at", "INTEGER", "NN"),
            ("order_role", "TEXT", "NN · DEF 'VIEWER' · CHECK"),
        ],
    )
    t_tickets = draw_table(
        C3X, 416, C3W, "tickets",
        [
            ("id", "INTEGER", "PK · AI"),
            ("order_id", "INTEGER", "FK · NN"),
            ("show_id", "INTEGER", "FK · NN"),
            ("seat", "INTEGER", "NN · CHECK(> 0)"),
            ("price", "INTEGER", "NN · CHECK(> 0)"),
            ("status", "TEXT", "NN · DEF 'SOLD' · CHECK"),
            ("processed_by", "INTEGER", "FK"),
            ("processed_at", "INTEGER", ""),
        ],
    )

    # --- 7 связей Crow's Foot (0 пересечений, контрастные линии для проектора) ---
    def row_y(tbl: dict[str, object], col: str) -> float:
        return float(tbl["rows"][col])  # type: ignore[index]

    esw = 1.9
    cf_scale = 1.15

    # 1. genres (1) — (0..N) plays (прямая вертикаль)
    gx = C1X + C1W / 2.0
    svg.polyline([(gx, float(t_genres["bottom"])), (gx, float(t_plays["y"]))], sw=esw)
    svg.crows_foot_end(gx, float(t_genres["bottom"]), "bottom", "1", sw=esw, scale=cf_scale)
    svg.crows_foot_end(gx, float(t_plays["y"]), "top", "0..N", sw=esw, scale=cf_scale)
    svg.text(gx + 14, (float(t_genres["bottom"]) + float(t_plays["y"])) / 2.0 + 4.5, "genre_id", size=13.0, fill=INK, anchor="start")

    # 2. plays.id (1) — (0..N) shows.play_id (коридор 1)
    y_p = row_y(t_plays, "id")
    y_sp = row_y(t_shows, "play_id")
    svg.polyline([(C1X + C1W, y_p), (517, y_p), (517, y_sp), (C2X, y_sp)], sw=esw)
    svg.crows_foot_end(C1X + C1W, y_p, "right", "1", sw=esw, scale=cf_scale)
    svg.crows_foot_end(C2X, y_sp, "left", "0..N", sw=esw, scale=cf_scale)

    # 3. halls (1) — (0..N) shows (прямая вертикаль снизу вверх)
    hx = C2X + C2W / 2.0
    svg.polyline([(hx, float(t_halls["y"])), (hx, float(t_shows["bottom"]))], sw=esw)
    svg.crows_foot_end(hx, float(t_halls["y"]), "top", "1", sw=esw, scale=cf_scale)
    svg.crows_foot_end(hx, float(t_shows["bottom"]), "bottom", "0..N", sw=esw, scale=cf_scale)
    svg.text(hx + 14, (float(t_shows["bottom"]) + float(t_halls["y"])) / 2.0 + 4.5, "hall_id", size=13.0, fill=INK, anchor="start")

    # 4. users.id (1) — (0..N) orders.user_id (верх коридора 2)
    y_u = row_y(t_users, "id")
    y_ou = row_y(t_orders, "user_id")
    svg.polyline([(C2X + C2W, y_u), (1060, y_u), (1060, y_ou), (C3X, y_ou)], sw=esw)
    svg.crows_foot_end(C2X + C2W, y_u, "right", "1", sw=esw, scale=cf_scale)
    svg.crows_foot_end(C3X, y_ou, "left", "0..N", sw=esw, scale=cf_scale)

    # 5. shows.id (1) — (0..N) orders.show_id (низ коридора 2, без пересечения с п. 4!)
    y_s = row_y(t_shows, "id")
    y_os = row_y(t_orders, "show_id")
    svg.polyline([(C2X + C2W, y_s), (1060, y_s), (1060, y_os), (C3X, y_os)], sw=esw)
    svg.crows_foot_end(C2X + C2W, y_s, "right", "1", sw=esw, scale=cf_scale)
    svg.crows_foot_end(C3X, y_os, "left", "0..N", sw=esw, scale=cf_scale)

    # 6. orders.(id, show_id) (1) — (0..N) tickets.(order_id, show_id) (прямая вертикаль)
    ox = C3X + C3W / 2.0
    ob = float(t_orders["bottom"])
    ty = float(t_tickets["y"])
    svg.polyline([(ox, ob), (ox, ty)], sw=esw)
    svg.crows_foot_end(ox, ob, "bottom", "1", sw=esw, scale=cf_scale)
    svg.crows_foot_end(ox, ty, "top", "0..N", sw=esw, scale=cf_scale)
    svg.text(ox + 16, (ob + ty) / 2.0 - 5, "(order_id, show_id)", size=13.2, bold=True, fill=INK, anchor="start")

    # 7. users (0..1) — (0..N) tickets.processed_by (верхний и правый внешний коридор — 0 пересечений!)
    ux_top = C2X + C2W / 2.0
    y_tp = row_y(t_tickets, "processed_by")
    svg.polyline([(ux_top, float(t_users["y"])), (ux_top, 18.0), (1580.0, 18.0), (1580.0, y_tp), (C3X + C3W, y_tp)], sw=esw)
    svg.crows_foot_end(ux_top, float(t_users["y"]), "top", "0..1", sw=esw, scale=cf_scale)
    svg.crows_foot_end(C3X + C3W, y_tp, "right", "0..N", sw=esw, scale=cf_scale)
    svg.edge_label(1320.0, 22.0, "processed_by", bold=False, size=12.5, bg_pad=4.0)

    return svg.save("slides/er-sqlite-v5.svg")


MAIN_NEW_BUILDERS = {
    "architecture": build_architecture_diagram,
    "use-cases": build_use_cases_diagram,
    "chen-er": build_chen_er_diagram,
}

MAIN_BUILDERS = {
    **MAIN_NEW_BUILDERS,
    "er-sqlite-v5": build_er_diagram,
}

SLIDE_BUILDERS = {
    "slide-architecture": build_architecture_slide,
    "slide-use-cases": build_use_cases_slide,
    "slide-chen-er": build_chen_er_slide,
    "slide-er-sqlite-v5": build_er_slide,
}

EXTRA_BUILDERS = {
    "flow-purchase": build_purchase_flow,
    "flow-ticket": build_ticket_flow,
    "flow-schedule": build_schedule_flow,
}

ALL_BUILDERS = {
    **MAIN_BUILDERS,
    **SLIDE_BUILDERS,
    **EXTRA_BUILDERS,
}


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Генератор диаграмм theater-mobile (стиль ПЗ Волкова)")
    parser.add_argument(
        "--set",
        dest="diagram_set",
        choices=("main", "main-new", "slides", "main-and-slides", "extra", "all"),
        default="main",
        help=(
            "Какой комплект генерировать: main (4 основных для А4), "
            "main-new (3 новых А4 без er-sqlite-v5), slides (4 для слайдов 16:9), "
            "main-and-slides (А4 + слайды 16:9, без flow-*), extra (3 доп. блок-схемы), all (все)"
        ),
    )
    parser.add_argument(
        "--only",
        help="Список имён схем через запятую (переопределяет --set). Доступны: " + ", ".join(ALL_BUILDERS),
    )
    parser.add_argument("--png", action="store_true", help="Также отрендерить PNG через ImageMagick")
    parser.add_argument("--density", type=int, default=240, help="DPI для экспорта PNG (по умолчанию 240 = 2.5×)")
    args = parser.parse_args(argv)

    if args.only:
        names = [n.strip() for n in args.only.split(",") if n.strip()]
        unknown = [n for n in names if n not in ALL_BUILDERS]
        if unknown:
            print(f"Неизвестные схемы: {', '.join(unknown)}", file=sys.stderr)
            print(f"Доступные схемы: {', '.join(ALL_BUILDERS)}", file=sys.stderr)
            return 2
        selected = [(n, ALL_BUILDERS[n]) for n in names]
    else:
        mapping = {
            "main": MAIN_BUILDERS,
            "main-new": MAIN_NEW_BUILDERS,
            "slides": SLIDE_BUILDERS,
            "main-and-slides": {**MAIN_BUILDERS, **SLIDE_BUILDERS},
            "extra": EXTRA_BUILDERS,
            "all": ALL_BUILDERS,
        }[args.diagram_set]
        selected = list(mapping.items())

    paths = [fn() for _, fn in selected]
    for p in paths:
        print(f"SVG saved: {p}")

    if WARNINGS:
        print("\nLAYOUT WARNINGS:")
        for w in WARNINGS:
            print("  !", w)
        return 1

    print("OK: zero text overflow warnings.")

    if args.png:
        pngs = export_png(paths, density=args.density)
        for p in pngs:
            print(f"PNG saved: {p}")

    return 0


if __name__ == "__main__":
    sys.exit(main())
