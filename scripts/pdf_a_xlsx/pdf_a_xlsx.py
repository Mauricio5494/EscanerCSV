#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
pdf_a_xlsx.py
-------------
Herramienta de línea de comandos que lee un PDF (generado a partir de una hoja de
cálculo) y produce un archivo .xlsx que calca su apariencia visual: rejilla de
celdas a partir de las líneas del PDF, texto posicionado, rellenos de color,
bordes, fuentes (tipo/tamaño/negrita/cursiva/color), celdas combinadas, anchura
de columnas y altura de filas.

Todas las páginas del PDF se vuelcan en UNA sola hoja, una detrás de otra, para
que el resultado sea una sola tabla de Excel en lugar de una hoja por página.

Uso:
    python pdf_a_xlsx.py <entrada.pdf> [salida.xlsx] [--sheet-name NOMBRE]

Dependencias: pdfplumber, openpyxl (instaladas en el .venv de esta carpeta).

Nota: al exportar un libro de cálculo a PDF se pierden las fórmulas vivas, por lo
que esta herramienta reproduce el contenido y el formato visual (valores, colores,
bordes, fuentes, combinaciones). No puede recuperar fórmulas que no estén
impresas en el PDF. Tampoco puede separar filas que el PDF haya fusionado
visualmente al suprimir las líneas horizontales internas.
"""

from __future__ import annotations

import argparse
import os
import sys
from collections import defaultdict
from dataclasses import dataclass
from typing import Dict, List, Optional, Tuple

import pdfplumber
from openpyxl import Workbook
from openpyxl.styles import Alignment, Border, Font, PatternFill, Side
from openpyxl.utils import get_column_letter

# ---------------------------------------------------------------------------
# Constantes
# ---------------------------------------------------------------------------

DEFAULT_FONT = "Trebuchet MS"
CLUSTER_TOL = 1.5          # pt: tolerancia para agrupar coordenadas cercanas
LINE_TOL = 2.0             # pt: tolerancia para considerar que una traza pasa por un borde
CENTER_TOL = 0.20          # fracción del ancho de celda para considerar texto centrado
RIGHT_TOL = 2.0            # pt: texto considerado alineado a la derecha si está cerca del borde
LINE_GAP_TOL = 1.5         # pt: dos líneas de texto se agrupan si están cerca verticalmente
FONT_SCALE = 1 / 0.9       # el PDF se exportó al ~90% del tamaño real de Excel


@dataclass
class CellRegion:
    """Región combinada (merged) detectada a partir de un relleno de fondo."""
    r0: int   # fila inicial (índice en la rejilla)
    r1: int   # fila final exclusiva
    c0: int   # columna inicial
    c1: int   # columna final exclusiva
    fill: Optional[str]  # color de relleno en hex ARGB (AARRGGBB) o None


# ---------------------------------------------------------------------------
# Utilidades de color y agrupación
# ---------------------------------------------------------------------------

def rgb_to_hex(color) -> Optional[str]:
    """Convierte un color a hex ARGB (AARRGGBB) con alpha opaco (FF).

    Devuelve None si no hay color. openpyxl almacena los colores de relleno,
    fuente y borde con 8 dígitos (alpha incluido); forzar alpha FF evita que los
    rellenos queden transparentes.
    """
    if color is None:
        return None
    if isinstance(color, (int, float)):
        v = int(max(0, min(255, round(float(color) * 255))))
        return f"FF{v:02X}{v:02X}{v:02X}"
    if isinstance(color, (tuple, list)) and len(color) >= 3:
        r, g, b = color[0], color[1], color[2]
        if any(v is None for v in (r, g, b)):
            return None
        return (
            "FF"
            f"{int(max(0, min(255, round(r * 255)))):02X}"
            f"{int(max(0, min(255, round(g * 255)))):02X}"
            f"{int(max(0, min(255, round(b * 255)))):02X}"
        )
    return None


def cluster(points: List[float], tol: float = CLUSTER_TOL) -> List[float]:
    """Agrupa coordenadas cercanas y devuelve los centros ordenados."""
    points = sorted(points)
    groups: List[List[float]] = []
    for v in points:
        placed = False
        for g in groups:
            mid = sum(g) / len(g)
            if abs(v - mid) <= tol:
                g.append(v)
                placed = True
                break
        if not placed:
            groups.append([v])
    return [round(sum(g) / len(g), 2) for g in groups]


def refine_rows(row_y: List[float], col_x: List[float], words: List[dict]) -> List[float]:
    """Divide bandas de fila muy altas (sin líneas internas entre ellas)
    usando la posición vertical del texto.

    Cuando celdas adyacentes verticalmente comparten el mismo relleno y no
    hay borde entre ellas, el PDF las fusiona en un único rect sin trazos
    internos. El texto, sin embargo, aparece en distintas alturas. Esta
    función divide esas bandas en sub-filas usando los centros de las
    palabras como referencia.

    No divide cuando todas las palabras en distintos niveles Y están en la
    misma columna (párrafo envuelto dentro de una celda merged).
    """
    if not words or len(row_y) < 2:
        return row_y

    heights = [row_y[i + 1] - row_y[i] for i in range(len(row_y) - 1)]
    if not heights:
        return row_y
    median_h = sorted(heights)[len(heights) // 2]

    # Centros de palabras agrupados (mismo renglón puede tener centros
    # ligeramente distintos por distintas fuentes o alineación)
    word_centers = sorted(round((w["top"] + w["bottom"]) / 2, 1) for w in words)
    center_clusters = cluster(word_centers, tol=2.0)

    new_bounds = [row_y[0]]
    for i in range(len(row_y) - 1):
        band_top = row_y[i]
        band_bottom = row_y[i + 1]
        band_h = band_bottom - band_top

        band_words = [w for w in words
                      if band_top < (w["top"] + w["bottom"]) / 2 < band_bottom]
        band_centers = [c for c in center_clusters if band_top < c < band_bottom]

        if band_h > 1.8 * median_h and len(band_centers) >= 2:
            # Dividir la banda en sub-filas usando los centros de las
            # palabras como referencia. Cada palabra se asignará luego a su
            # celda (r, c) según su posición X, independientemente de la fila
            # en la que caiga; así nombres en columna A y cédulas en columna H
            # de la misma línea visual quedan en la misma fila pero celdas
            # distintas, y no se amontonan en una sola celda.
            split_points = [band_top]
            for j in range(len(band_centers) - 1):
                mid = (band_centers[j] + band_centers[j + 1]) / 2
                split_points.append(mid)
            split_points.append(band_bottom)
            for sp in split_points[1:]:
                new_bounds.append(round(sp, 1))
        else:
            new_bounds.append(band_bottom)

    return cluster(new_bounds, tol=1.0)


# ---------------------------------------------------------------------------
# Trazos unificados (líneas + aristas)
# ---------------------------------------------------------------------------

def _page_strokes(page) -> List[dict]:
    """Devuelve una lista unificada de trazos (líneas y aristas) con orientación.

    Cada trazo tiene: orientation ('v'|'h'), coord (posición fija), start y end
    (rango en el otro eje), linewidth y color de trazo.
    """
    strokes: List[dict] = []

    for ln in page.lines:
        x0, x1 = ln["x0"], ln["x1"]
        t0, t1 = ln["top"], ln["bottom"]
        if abs(x0 - x1) < 0.5:
            # trazo vertical
            strokes.append({
                "orientation": "v",
                "x": (x0 + x1) / 2,
                "start": min(t0, t1),
                "end": max(t0, t1),
                "linewidth": float(ln.get("line_width") or 0) or 1.0,
                "color": ln.get("stroking_color"),
            })
        elif abs(t0 - t1) < 0.5:
            # trazo horizontal
            strokes.append({
                "orientation": "h",
                "x": (t0 + t1) / 2,
                "start": min(x0, x1),
                "end": max(x0, x1),
                "linewidth": float(ln.get("line_width") or 0) or 1.0,
                "color": ln.get("stroking_color"),
            })

    for e in page.edges:
        orient = e.get("orientation")
        if orient == "v":
            strokes.append({
                "orientation": "v",
                "x": e["x0"],
                "start": min(e["top"], e["bottom"]),
                "end": max(e["top"], e["bottom"]),
                "linewidth": float(e.get("linewidth") or 0),
                "color": e.get("stroking_color"),
            })
        elif orient == "h":
            strokes.append({
                "orientation": "h",
                "x": e["top"],
                "start": min(e["x0"], e["x1"]),
                "end": max(e["x0"], e["x1"]),
                "linewidth": float(e.get("linewidth") or 0),
                "color": e.get("stroking_color"),
            })

    return strokes


# ---------------------------------------------------------------------------
# Detección de la rejilla (columnas y filas)
# ---------------------------------------------------------------------------

def page_grid(page) -> Tuple[List[float], List[float]]:
    """Devuelve los límites X de columnas y Y de filas de la página."""
    vx: List[float] = []
    hy: List[float] = []
    for s in _page_strokes(page):
        if s["orientation"] == "v":
            vx.append(s["x"])
        else:
            hy.append(s["x"])
    for r in page.rects:
        vx += [r["x0"], r["x1"]]
        hy += [r["top"], r["bottom"]]
    col_x = cluster(vx)
    row_y = cluster(hy)
    return col_x, row_y


def cell_index(pos: float, bounds: List[float]) -> Optional[int]:
    """Devuelve el índice del intervalo que contiene `pos`, o None."""
    for i in range(len(bounds) - 1):
        if bounds[i] - 0.5 <= pos < bounds[i + 1] + 0.5:
            return i
    return None


# ---------------------------------------------------------------------------
# Celdas combinadas (merged) a partir de los rellenos
# ---------------------------------------------------------------------------

def rect_grid_region(rect, col_x: List[float], row_y: List[float]) -> Optional[Tuple[int, int, int, int]]:
    """Si el rect cubre un bloque rectangular de la rejilla, devuelve
    (c0, c1, r0, r1) (c1 y r1 exclusivos). Devuelve None si no encaja."""
    c0 = cell_index(rect["x0"], col_x)
    c1 = cell_index(rect["x1"], col_x)
    r0 = cell_index(rect["top"], row_y)
    r1 = cell_index(rect["bottom"], row_y)
    if c0 is None or r0 is None:
        return None
    # c1/r1 son índices de intervalo (inclusive); convertir a exclusive.
    # Si x1/y1 cae más allá del último límite clusterizado, usar el último intervalo.
    if c1 is None:
        c1 = len(col_x) - 2
    if r1 is None:
        r1 = len(row_y) - 2
    c1 += 1
    r1 += 1
    if c1 <= c0:
        c1 = c0 + 1
    if r1 <= r0:
        r1 = r0 + 1
    return c0, c1, r0, r1


def has_internal_line(strokes, col_x: List[float], row_y: List[float],
                      c0: int, c1: int, r0: int, r1: int) -> bool:
    """Devuelve True si hay un trazo dentro del bloque (c0..c1, r0..r1) que lo
    divide (línea vertical entre columnas o horizontal entre filas)."""
    for s in strokes:
        if s["orientation"] == "v":
            x = s["x"]
            for c in range(c0 + 1, c1):
                if abs(x - col_x[c]) <= LINE_TOL:
                    if s["start"] < row_y[r1] - 1 and s["end"] > row_y[r0] + 1:
                        return True
        elif s["orientation"] == "h":
            y = s["x"]
            for r in range(r0 + 1, r1):
                if abs(y - row_y[r]) <= LINE_TOL:
                    if s["start"] < col_x[c1] - 1 and s["end"] > col_x[c0] + 1:
                        return True
    return False


def detect_merged_regions(page, col_x: List[float], row_y: List[float],
                          strokes, words: List[dict]) -> List[CellRegion]:
    """Detecta bloques combinados a partir de rects con relleno.

    Acepta bloques de varias filas y también bloques de una sola fila que
    abarquen varias columnas (celdas merged horizontales). Un rect con
    relleno que cubre un bloque rectangular de la rejilla se convierte en
    una región merged, salvo que haya trazos internos que lo dividan.
    """
    regions: List[CellRegion] = []
    seen = set()
    for rect in page.rects:
        if not rect.get("fill"):
            continue
        region = rect_grid_region(rect, col_x, row_y)
        if region is None:
            continue
        c0, c1e, r0, r1e = region
        if (c1e - c0) <= 1 and (r1e - r0) <= 1:
            continue  # una sola celda, no es combinación
        key = (r0, r1e, c0, c1e)
        if key in seen:
            continue
        seen.add(key)
        fill = rgb_to_hex(rect.get("non_stroking_color"))
        # Niveles Y del texto dentro del bloque (solo relevante si hay varias filas)
        if r1e - r0 > 1:
            y_levels = set()
            for w in words:
                cx = (w["x0"] + w["x1"]) / 2
                cy = (w["top"] + w["bottom"]) / 2
                wc = cell_index(cx, col_x)
                wr = cell_index(cy, row_y)
                if wc is None or wr is None:
                    continue
                if c0 <= wc < c1e and r0 <= wr < r1e:
                    y_levels.add(round(cy, 1))
            y_levels = cluster(list(y_levels), tol=2.0)
            if len(y_levels) >= 2:
                continue  # texto en varios niveles Y → dividir por fila
        if has_internal_line(strokes, col_x, row_y, c0, c1e, r0, r1e):
            continue  # hay trazos internos, no es un bloque merged simple
        regions.append(CellRegion(r0=r0, r1=r1e, c0=c0, c1=c1e, fill=fill))
    return regions


def detect_horizontal_merges(col_x: List[float], row_y: List[float],
                             strokes, cell_fill: Dict[Tuple[int, int], Optional[str]],
                             cell_has_text: set,
                             n_rows: int, n_cols: int) -> List[CellRegion]:
    """Detecta fusiones horizontales de una sola fila: celdas adyacentes con
    mismo relleno y sin borde vertical entre ellas.

    No se considera el borde exterior de la tabla (primera y última columna
    de la rejilla) como división interna, solo las líneas entre celdas.

    No fusiona cuando hay texto en celdas no contiguas dentro del rango
    (p. ej. nombre en columna A y cédula en columna H con celdas intermedias
    vacías): son celdas separadas que coinciden en color, no un merged real.
    """
    regions: List[CellRegion] = []
    last_x = col_x[-1]
    first_x = col_x[0]
    for r in range(n_rows):
        c = 0
        while c < n_cols:
            fill = cell_fill.get((r, c))
            if fill is None:
                c += 1
                continue
            c1 = c + 1
            while c1 < n_cols:
                if cell_fill.get((r, c1)) != fill:
                    break
                border_x = col_x[c1]
                if abs(border_x - last_x) <= LINE_TOL:
                    c1 += 1
                    continue
                border = side_for(strokes, border_x, row_y[r], row_y[r + 1], True)
                if border is not None:
                    break
                c1 += 1
            if c1 - c > 1:
                text_cells = [cc for cc in range(c, c1) if (r, cc) in cell_has_text]
                if len(text_cells) > 1:
                    contiguous = all(
                        text_cells[i + 1] == text_cells[i] + 1
                        for i in range(len(text_cells) - 1)
                    )
                    if not contiguous:
                        c = c1
                        continue
                regions.append(CellRegion(r0=r, r1=r + 1, c0=c, c1=c1, fill=fill))
            c = c1
    return regions


# ---------------------------------------------------------------------------
# Estilo de fuente a partir de los caracteres de una celda
# ---------------------------------------------------------------------------

def font_name_of(fontname: str) -> str:
    """Normaliza el nombre de fuente de pdfplumber a un nombre de Excel."""
    name = fontname or ""
    if "Trebuchet" in name:
        return DEFAULT_FONT
    base = name.split("+")[-1] if "+" in name else name
    for token in ("-Bold", "-Italic", "-BoldItalic", "Bold", "Italic"):
        base = base.replace(token, "")
    return base or DEFAULT_FONT


def font_style_for(chars: List[dict]) -> Font:
    """Construye un Font de openpyxl a partir de los caracteres de una celda."""
    if not chars:
        return Font(name=DEFAULT_FONT, size=10)
    c0 = chars[0]
    fname = font_name_of(c0.get("fontname", ""))
    bold = "Bold" in (c0.get("fontname") or "")
    italic = "Italic" in (c0.get("fontname") or "")
    size = round(float(c0.get("size") or 10) * FONT_SCALE)
    color = rgb_to_hex(c0.get("non_stroking_color"))
    return Font(name=fname, size=size, bold=bold, italic=italic, color=color)


# ---------------------------------------------------------------------------
# Alineación de una celda a partir de la posición de su texto
# ---------------------------------------------------------------------------

def alignment_for(words: List[dict], cx0: float, cx1: float, cy0: float, cy1: float,
                  merged: bool) -> Alignment:
    """Adivina la alineación de una celda, de forma muy conservadora.

    openpyxl/Excel deja h=None y v=None (valores por defecto) en la mayoría de
    celdas; solo se asigna alineación explícita cuando el texto lo indica
    claramente (centrado, derecha) o es un bloque merged con texto largo.
    """
    cw = cx1 - cx0
    h = None
    v = None
    wrap = False

    if words:
        xs = [w["x0"] for w in words] + [w["x1"] for w in words]
        tx_center = (min(xs) + max(xs)) / 2
        cell_center = (cx0 + cx1) / 2
        cheight = cy1 - cy0
        max_word_h = max((w["bottom"] - w["top"]) for w in words)
        texto = " ".join(w["text"] for w in words)

        # Texto largo merged: centrado vertical y wrap solo si el texto
        # claramente no cabe en una sola línea de la celda.
        if merged and len(texto) > 40 and max_word_h > cheight * 0.5:
            v = "center"
            wrap = True
        else:
            # Alineación horizontal: centro solo si está claramente centrado
            if abs(tx_center - cell_center) <= cw * CENTER_TOL:
                h = "center"
            elif max(xs) >= cx1 - RIGHT_TOL:
                h = "right"
            # left queda como None (por defecto de Excel)

    return Alignment(horizontal=h, vertical=v, wrap_text=wrap)


# ---------------------------------------------------------------------------
# Bordes de una celda a partir de los trazos del PDF
# ---------------------------------------------------------------------------

def side_for(strokes, x: float, y0: float, y1: float, vertical: bool) -> Optional[Side]:
    """Busca una línea en el borde (x) que solape el rango [y0, y1]."""
    for s in strokes:
        if vertical and s["orientation"] != "v":
            continue
        if not vertical and s["orientation"] != "h":
            continue
        if abs(s["x"] - x) > LINE_TOL:
            continue
        if s["start"] < y1 - 1 and s["end"] > y0 + 1:
            lw = float(s["linewidth"] or 0)
            if lw <= 0:
                continue
            style = "thin" if lw < 1.5 else "medium"
            color = rgb_to_hex(s["color"]) or "FF000000"
            return Side(style=style, color=color)
    return None


def borders_for_cell(strokes, cx0: float, cx1: float, cy0: float, cy1: float) -> Border:
    return Border(
        left=side_for(strokes, cx0, cy0, cy1, True),
        right=side_for(strokes, cx1, cy0, cy1, True),
        top=side_for(strokes, cy0, cx0, cx1, False),
        bottom=side_for(strokes, cy1, cx0, cx1, False),
    )


# ---------------------------------------------------------------------------
# Construcción de la hoja
# ---------------------------------------------------------------------------

def pt_to_excel_width(pt: float) -> float:
    """Convierte puntos de ancho PDF a unidades de ancho de columna de Excel."""
    return max(2.0, pt / 6.5)


def build_sheet(ws, page, col_x: List[float], row_y: List[float],
                multirow_regions: List[CellRegion], strokes,
                fila_offset: int, words: Optional[List[dict]] = None) -> None:
    """Rellena una hoja de openpyxl con el contenido de una página PDF.

    `fila_offset` es el número de fila de Excel (1-based) donde empieza esta
    página, para poder concatenar varias páginas en una misma hoja.
    """
    n_rows = len(row_y) - 1
    n_cols = len(col_x) - 1

    if words is None:
        words = page.extract_words(extra_attrs=["size", "fontname", "non_stroking_color"])

    # Relleno de cada celda individual a partir de rects con fill
    cell_fill: Dict[Tuple[int, int], Optional[str]] = {}
    for rect in page.rects:
        if not rect.get("fill"):
            continue
        region = rect_grid_region(rect, col_x, row_y)
        if region is None:
            continue
        c0, c1e, r0, r1e = region
        fill = rgb_to_hex(rect.get("non_stroking_color"))
        if not fill:
            continue
        for r in range(r0, r1e):
            for c in range(c0, c1e):
                cell_fill[(r, c)] = fill

    # Fusiones: bloques multi-fila + fusiones horizontales de una sola fila
    cell_has_text: set = set()
    for w in words:
        cx = (w["x0"] + w["x1"]) / 2
        cy = (w["top"] + w["bottom"]) / 2
        c = cell_index(cx, col_x)
        r = cell_index(cy, row_y)
        if c is not None and r is not None:
            cell_has_text.add((r, c))
    h_regions = detect_horizontal_merges(col_x, row_y, strokes, cell_fill,
                                         cell_has_text, n_rows, n_cols)
    all_regions = list(multirow_regions) + h_regions

    # Índice de regiones combinadas: (r, c) -> región que la contiene
    region_of: Dict[Tuple[int, int], CellRegion] = {}
    for reg in all_regions:
        for r in range(reg.r0, reg.r1):
            for c in range(reg.c0, reg.c1):
                region_of[(r, c)] = reg

    # Anchura de columnas y altura de filas (en puntos del PDF)
    col_widths = [col_x[i + 1] - col_x[i] for i in range(n_cols)]
    row_heights = [row_y[i + 1] - row_y[i] for i in range(n_rows)]
    for i, w in enumerate(col_widths, start=1):
        ws.column_dimensions[get_column_letter(i)].width = pt_to_excel_width(w)
    for i, h in enumerate(row_heights, start=1):
        ws.row_dimensions[fila_offset + i - 1].height = h

    # Agrupar palabras por celda
    cell_words: Dict[Tuple[int, int], List[dict]] = defaultdict(list)
    for w in words:
        cx = (w["x0"] + w["x1"]) / 2
        cy = (w["top"] + w["bottom"]) / 2
        c = cell_index(cx, col_x)
        r = cell_index(cy, row_y)
        if c is None or r is None:
            continue
        reg = region_of.get((r, c))
        if reg is not None:
            r, c = reg.r0, reg.c0
        cell_words[(r, c)].append(w)

    # Escribir cada celda de la rejilla
    for r in range(n_rows):
        excel_r = fila_offset + r
        for c in range(n_cols):
            excel_c = c + 1
            reg = region_of.get((r, c))
            if reg is not None and (r, c) != (reg.r0, reg.c0):
                continue  # solo el ancla escribe contenido/estilo
            # Para celdas merged, usar el rango completo de la región (no
            # solo la columna/fila del ancla) al calcular alineación y bordes.
            if reg is not None and (r, c) == (reg.r0, reg.c0):
                cx0, cx1 = col_x[reg.c0], col_x[reg.c1]
                cy0, cy1 = row_y[reg.r0], row_y[reg.r1]
            else:
                cx0, cx1 = col_x[c], col_x[c + 1]
                cy0, cy1 = row_y[r], row_y[r + 1]

            words_here = cell_words.get((r, c), [])
            texto = " ".join(w["text"] for w in sorted(words_here, key=lambda w: (w["top"], w["x0"])))
            texto = " ".join(texto.split())

            cell = ws.cell(row=excel_r, column=excel_c)
            if texto:
                if " " not in texto:
                    try:
                        num_texto = texto.replace(",", ".")
                        cell.value = float(num_texto) if ("," in texto or "." in texto) else int(texto)
                    except ValueError:
                        cell.value = texto
                else:
                    cell.value = texto
            else:
                cell.value = None

            cell.font = font_style_for(words_here)

            fill = cell_fill.get((r, c))
            if fill:
                cell.fill = PatternFill("solid", fgColor=fill)

            cell.border = borders_for_cell(strokes, cx0, cx1, cy0, cy1)

            merged = reg is not None
            cell.alignment = alignment_for(words_here, cx0, cx1, cy0, cy1, merged)

    # Combinar celdas al final (después de escribir todos los valores)
    for reg in all_regions:
        if (reg.r1 - reg.r0) > 1 or (reg.c1 - reg.c0) > 1:
            ws.merge_cells(start_row=reg.r0 + fila_offset, start_column=reg.c0 + 1,
                           end_row=reg.r1 - 1 + fila_offset, end_column=reg.c1)


def _collect_all_vx(pdf) -> List[float]:
    """Recopila todos los límites verticales (x) de todas las páginas para
    hacer un clustering global de columnas. Así todas las páginas comparten
    la misma rejilla de columnas y el resultado tiene el ancho completo de la
    tabla (no solo las columnas que detecta cada página por separado)."""
    all_vx: List[float] = []
    for page in pdf.pages:
        for s in _page_strokes(page):
            if s["orientation"] == "v":
                all_vx.append(s["x"])
        for r in page.rects:
            all_vx += [r["x0"], r["x1"]]
    return all_vx


def convert(pdf_path: str, xlsx_path: str, sheet_name: Optional[str] = None) -> None:
    wb = Workbook()
    wb.remove(wb.active)

    if not sheet_name:
        sheet_name = os.path.splitext(os.path.basename(pdf_path))[0]
    # Excel limita los nombres de hoja a 31 caracteres
    sheet_name = sheet_name[:31]

    with pdfplumber.open(pdf_path) as pdf:
        # Rejilla de columnas global (todas las páginas juntas)
        col_x = cluster(_collect_all_vx(pdf))
        if len(col_x) < 2:
            return

        fila_offset = 1
        ws = None
        for i, page in enumerate(pdf.pages):
            _, row_y = page_grid(page)
            if len(row_y) < 2:
                continue
            words = page.extract_words(extra_attrs=["size", "fontname", "non_stroking_color"])
            row_y = refine_rows(row_y, col_x, words)
            strokes = _page_strokes(page)
            multirow_regions = detect_merged_regions(page, col_x, row_y, strokes, words)
            if ws is None:
                ws = wb.create_sheet(title=sheet_name)
            build_sheet(ws, page, col_x, row_y, multirow_regions, strokes, fila_offset, words)
            fila_offset += len(row_y) - 1

    wb.save(xlsx_path)


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(
        description="Convierte un PDF con tablas a .xlsx calcando su aspecto visual.")
    parser.add_argument("pdf", help="Ruta al archivo PDF de entrada")
    parser.add_argument("xlsx", nargs="?", help="Ruta del archivo XLSX de salida")
    parser.add_argument("--sheet-name", default=None, help="Nombre de la hoja de Excel")
    args = parser.parse_args(argv)

    xlsx_path = args.xlsx
    if not xlsx_path:
        base = os.path.splitext(args.pdf)[0]
        xlsx_path = base + ".xlsx"

    convert(args.pdf, xlsx_path, sheet_name=args.sheet_name)
    print(f"OK: {args.pdf} -> {xlsx_path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
