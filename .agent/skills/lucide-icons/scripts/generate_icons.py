"""Generate Lucide icon pack for PoltavaLight:
 - Compose ImageVectors -> app/src/main/java/com/poltavalight/ui/icons/LucideIcons.kt
 - Widget VectorDrawables -> app/src/main/res/drawable/ic_lucide_*.xml (+ overrides widget icons)
Lucide is ISC licensed (https://lucide.dev).
"""
import os, re, requests
import xml.etree.ElementTree as ET

ROOT = r'C:\Users\USER\.gemini\antigravity\scratch\All_Projects\PoltavaLight'
SVG_DIR = os.path.join(ROOT, '.agent', 'skills', 'lucide-icons', 'svg')
KT = os.path.join(ROOT, 'app', 'src', 'main', 'java', 'com', 'poltavalight', 'ui', 'icons', 'LucideIcons.kt')
DRAW = os.path.join(ROOT, 'app', 'src', 'main', 'res', 'drawable')

extra = ['triangle-alert', 'cloud-off', 'layout-grid', 'washing-machine', 'chevron-right', 'radio']
for name in extra:
    p = os.path.join(SVG_DIR, name + '.svg')
    if not os.path.exists(p):
        r = requests.get(f'https://cdn.jsdelivr.net/npm/lucide-static@latest/icons/{name}.svg')
        if r.status_code == 200:
            open(p, 'wb').write(r.content)
        else:
            print('missing', name, r.status_code)

def f(v):
    return float(v)

def shape_to_path(tag, a):
    if tag == 'path':
        return a['d']
    if tag == 'circle':
        cx, cy, r = f(a['cx']), f(a['cy']), f(a['r'])
        return f'M{cx - r} {cy}a{r} {r} 0 1 0 {2 * r} 0a{r} {r} 0 1 0 {-2 * r} 0'
    if tag == 'line':
        return f"M{a['x1']} {a['y1']}L{a['x2']} {a['y2']}"
    if tag in ('polyline', 'polygon'):
        pts = re.split(r'[\s,]+', a['points'].strip())
        pairs = [f'{pts[i]} {pts[i + 1]}' for i in range(0, len(pts), 2)]
        d = 'M' + 'L'.join(pairs)
        return d + ('Z' if tag == 'polygon' else '')
    if tag == 'rect':
        x, y, w, h = f(a.get('x', 0)), f(a.get('y', 0)), f(a['width']), f(a['height'])
        rx = f(a.get('rx', a.get('ry', 0)))
        if rx == 0:
            return f'M{x} {y}h{w}v{h}h{-w}Z'
        return (f'M{x + rx} {y}h{w - 2 * rx}a{rx} {rx} 0 0 1 {rx} {rx}v{h - 2 * rx}'
                f'a{rx} {rx} 0 0 1 {-rx} {rx}h{-(w - 2 * rx)}a{rx} {rx} 0 0 1 {-rx} {-rx}'
                f'v{-(h - 2 * rx)}a{rx} {rx} 0 0 1 {rx} {-rx}Z')
    return None

def normalize_path(d):
    # Ensure spaces between consecutive decimal numbers (e.g. "13.232.672" -> "13.232 .672", ".5.5" -> ".5 .5")
    d = re.sub(r'(\.\d+)(?=\.)', r'\1 ', d)
    # Ensure spaces before negative numbers glued to digits (e.g. "0-1.93" -> "0 -1.93")
    d = re.sub(r'(\d)(-\d|\-\.)', r'\1 \2', d)
    return re.sub(r'\s+', ' ', d).strip()

def parse(path):
    tree = ET.parse(path)
    out = []
    for el in tree.getroot().iter():
        tag = el.tag.split('}')[-1]
        if tag == 'svg':
            continue
        d = shape_to_path(tag, el.attrib)
        if d:
            out.append(normalize_path(d))
    return out

def camel(name):
    return ''.join(p.capitalize() for p in name.split('-'))

icons = {}
for fn in sorted(os.listdir(SVG_DIR)):
    if fn.endswith('.svg'):
        icons[fn[:-4]] = parse(os.path.join(SVG_DIR, fn))

# ---- Compose ImageVectors ----
os.makedirs(os.path.dirname(KT), exist_ok=True)
lines = [
    'package com.poltavalight.ui.icons',
    '',
    '// AUTO-GENERATED from Lucide SVGs (ISC License, https://lucide.dev)',
    '// Generator: .agent/skills/lucide-icons/scripts/generate_icons.py',
    '',
    'import androidx.compose.ui.graphics.Color',
    'import androidx.compose.ui.graphics.SolidColor',
    'import androidx.compose.ui.graphics.StrokeCap',
    'import androidx.compose.ui.graphics.StrokeJoin',
    'import androidx.compose.ui.graphics.vector.ImageVector',
    'import androidx.compose.ui.graphics.vector.addPathNodes',
    'import androidx.compose.ui.unit.dp',
    '',
    'private fun lucide(name: String, vararg paths: String): ImageVector {',
    '    val b = ImageVector.Builder(',
    '        name = "lucide.$name",',
    '        defaultWidth = 24.dp,',
    '        defaultHeight = 24.dp,',
    '        viewportWidth = 24f,',
    '        viewportHeight = 24f',
    '    )',
    '    for (p in paths) {',
    '        b.addPath(',
    '            pathData = addPathNodes(p),',
    '            fill = null,',
    '            stroke = SolidColor(Color.White),',
    '            strokeLineWidth = 2f,',
    '            strokeLineCap = StrokeCap.Round,',
    '            strokeLineJoin = StrokeJoin.Round',
    '        )',
    '    }',
    '    return b.build()',
    '}',
    '',
    '/** Lucide icon set used across the app. Tint with Icon(tint = ...). */',
    'object Lucide {',
]
for name, paths in icons.items():
    args = ', '.join('"' + p.replace('"', '\\"') + '"' for p in paths)
    lines.append(f'    val {camel(name)}: ImageVector by lazy {{ lucide("{name}", {args}) }}')
lines.append('}')
open(KT, 'w', encoding='utf-8').write('\n'.join(lines) + '\n')
print('Compose icons:', len(icons))

# ---- Widget vector drawables ----
def vector_xml(paths, color='#FFFFFF', size=24, sw=2):
    body = ''.join(
        f'\n    <path\n        android:pathData="{p}"\n        android:fillColor="#00000000"\n'
        f'        android:strokeColor="{color}"\n        android:strokeWidth="{sw}"\n'
        f'        android:strokeLineCap="round"\n        android:strokeLineJoin="round" />'
        for p in paths)
    return (f'<?xml version="1.0" encoding="utf-8"?>\n<!-- Lucide icon (ISC). Auto-generated. -->\n'
            f'<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:width="{size}dp"\n    android:height="{size}dp"\n'
            f'    android:viewportWidth="24"\n    android:viewportHeight="24">{body}\n</vector>\n')

widget_map = {
    'ic_widget_bulb_on': ('lightbulb', '#FFFFFF', 26),
    'ic_widget_bulb_off': ('lightbulb-off', '#FFFFFF', 26),
    'ic_refresh_widget': ('refresh-cw', '#94A3B8', 24),
}
for res, (icon, color, size) in widget_map.items():
    open(os.path.join(DRAW, res + '.xml'), 'w', encoding='utf-8').write(vector_xml(icons[icon], color, size))
for icon in ['zap', 'zap-off', 'lightbulb', 'lightbulb-off', 'refresh-cw', 'clock']:
    res = 'ic_lucide_' + icon.replace('-', '_')
    open(os.path.join(DRAW, res + '.xml'), 'w', encoding='utf-8').write(vector_xml(icons[icon]))
print('Widget drawables written')
