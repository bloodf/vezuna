#!/usr/bin/env python3
"""
Generate Google Play Store visual assets for Vezuna across en-US, pt-BR, and es-ES
from synthetic-fixture real app screenshots.

Outputs (all verified against Google Play Store specs):
  - icon-512x512.png                              (512x512 PNG)
  - <locale>/feature-graphic-1024x500.png         (1024x500 24-bit RGB PNG)
  - <locale>/phone/01..06-*.png                   (1080x1920 24-bit RGB PNG)
  - <locale>/tablet-7in/01..02-*.png              (1200x1920 24-bit RGB PNG)
  - <locale>/tablet-10in/01..02-*.png             (1920x1200 24-bit RGB PNG)

Usage:
  python3 tools/release/generate_play_store_assets.py <raw-dir> <out-dir>
"""

from __future__ import annotations

import os
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[2]
FONT_BOLD = ROOT / "brand/fonts/PlusJakartaSans-Bold.ttf"
FONT_SEMIBOLD = ROOT / "brand/fonts/PlusJakartaSans-SemiBold.ttf"
FONT_MEDIUM = ROOT / "brand/fonts/NotoSans-Medium.ttf"
ICON_SRC = ROOT / "brand/icons/android/play-store-512.png"
MARK_SRC = ROOT / "brand/logos/mark-color.png"
MARK_DARK_BG_SRC = ROOT / "brand/logos/mark-dark.png"

PINE = (16, 55, 58)
PINE_LIGHT = (24, 82, 84)
MINT = (107, 228, 191)
MINT_SOFT = (217, 247, 237)
PAPER = (244, 246, 241)
PEACH_SOFT = (255, 240, 232)
LAVENDER_SOFT = (239, 235, 255)
INK = (16, 55, 58)
MUTED_DARK = (74, 102, 104)
MUTED_LIGHT = (198, 232, 224)
WHITE = (255, 255, 255)

LOCALES = {
    "en-US": {
        "feature_headline": "Your family's health,\nprivate on your device.",
        "feature_pill": "100% Free  •  Encrypted  •  AI Assistant",
        "phone": [
            ("01-today", "Dashboard", "TODAY", "Family health in one calm view", "Labs, medications, and vitals organized in separate profiles.", "pine"),
            ("02-ai-assistant", "AiChat", "AI HEALTH ASSISTANT", "Chat with your health records", "Pre-made health prompts with ChatGPT, Gemini, Claude, or offline AI.", "paper"),
            ("03-lab-reports", "Labs", "LAB REPORTS", "Import PDFs with human review", "Extract lab results and confirm every value before saving.", "mint"),
            ("04-medications", "Medications", "CARE & REMINDERS", "Never miss a daily dose", "Private local reminders, dose history, and supply tracking.", "peach"),
            ("05-trends-vitals", "Trends", "TRENDS & VITALS", "Track labs & watch vitals", "Follow lab history alongside Health Connect sleep, HR & steps.", "lavender"),
            ("06-offline-ai", "Models", "PRIVACY FIRST", "Offline AI or your cloud", "Run Gemma 100% offline or connect ChatGPT & your own API keys.", "pine"),
        ],
        "tablet7": [
            ("01-overview", "Dashboard", "VEZUNA FOR ANDROID", "Your household health vault", "Encrypted on-device lab reports, medications, and vitals.", "pine"),
            ("02-ai-and-trends", "AiChat", "AI HEALTH ASSISTANT", "Clear answers from your records", "Ask about exams, medications, and sleep — offline or via ChatGPT.", "paper"),
        ],
        "tablet10": [
            ("01-overview", "Dashboard", "Labs", "100% FREE & ENCRYPTED", "Organize exams, meds & profiles", "Import lab PDFs, confirm values, and keep your household organized.", "pine"),
            ("02-ai-and-trends", "AiChat", "Trends", "AI ASSISTANT & VITALS", "Understand trends & prepare visits", "Chat with your health data and follow Health Connect watch metrics.", "paper"),
        ],
    },
    "pt-BR": {
        "feature_headline": "A saúde da família,\nprivada no seu celular.",
        "feature_pill": "100% Grátis  •  Criptografado  •  IA",
        "phone": [
            ("01-today", "Dashboard", "HOJE", "A saúde da família em um só lugar", "Exames, remédios e sinais vitais em perfis separados.", "pine"),
            ("02-ai-assistant", "AiChat", "ASSISTENTE DE IA", "Converse com seus dados de saúde", "Perguntas prontas com ChatGPT, Gemini, Claude ou IA offline.", "paper"),
            ("03-lab-reports", "Labs", "EXAMES E LAUDOS", "Importe PDFs com revisão humana", "Extraia resultados de laudos e confirme cada valor antes de salvar.", "mint"),
            ("04-medications", "Medications", "CUIDADOS", "Nunca perca um horário", "Lembretes privados, histórico de doses e controle de estoque.", "peach"),
            ("05-trends-vitals", "Trends", "TENDÊNCIAS", "Evolução de exames e relógio", "Acompanhe exames e sono, batimentos, peso e HRV do Health Connect.", "lavender"),
            ("06-offline-ai", "Models", "PRIVACIDADE TOTAL", "IA offline ou sua nuvem", "Rode Gemma 100% offline ou use sua conta ChatGPT e chaves de API.", "pine"),
        ],
        "tablet7": [
            ("01-overview", "Dashboard", "VEZUNA PARA ANDROID", "Seu cofre de saúde da família", "Exames, medicamentos e sinais vitais criptografados no aparelho.", "pine"),
            ("02-ai-and-trends", "AiChat", "ASSISTENTE DE SAÚDE", "Respostas claras sobre seus exames", "Pergunte sobre laudos, remédios e sono — offline ou via ChatGPT.", "paper"),
        ],
        "tablet10": [
            ("01-overview", "Dashboard", "Labs", "100% GRÁTIS E CRIPTOGRAFADO", "Organize exames, remédios e perfis", "Importe laudos em PDF, confirme valores e acompanhe toda a família.", "pine"),
            ("02-ai-and-trends", "AiChat", "Trends", "IA E SINAIS VITAIS", "Entenda padrões e prepare consultas", "Converse com sua IA de saúde e veja métricas do relógio.", "paper"),
        ],
    },
    "es-ES": {
        "feature_headline": "La salud de tu familia,\nprivada en tu teléfono.",
        "feature_pill": "100% Gratis  •  Cifrado  •  Asistente IA",
        "phone": [
            ("01-today", "Dashboard", "HOY", "Salud familiar en un solo lugar", "Análisis, medicamentos y signos vitales en perfiles separados.", "pine"),
            ("02-ai-assistant", "AiChat", "ASISTENTE IA", "Chatea con tus datos de salud", "Preguntas listas con ChatGPT, Gemini, Claude o IA sin conexión.", "paper"),
            ("03-lab-reports", "Labs", "ANÁLISIS", "Importa PDFs con revisión humana", "Extrae resultados de laboratorio y confirma cada valor.", "mint"),
            ("04-medications", "Medications", "CUIDADOS", "No olvides ninguna dosis", "Recordatorios privados, historial de tomas y control de reservas.", "peach"),
            ("05-trends-vitals", "Trends", "TENDENCIAS", "Sigue análisis y signos vitales", "Consulta tu historial junto a sueño, pulso y pasos de Health Connect.", "lavender"),
            ("06-offline-ai", "Models", "PRIVACIDAD TOTAL", "IA local o tu nube", "Ejecuta Gemma sin conexión o conecta ChatGPT y tus claves API.", "pine"),
        ],
        "tablet7": [
            ("01-overview", "Dashboard", "VEZUNA PARA ANDROID", "Tu bóveda familiar de salud", "Análisis, medicamentos y signos vitales cifrados en tu dispositivo.", "pine"),
            ("02-ai-and-trends", "AiChat", "ASISTENTE DE SALUD", "Respuestas claras de tus registros", "Consulta sobre análisis, medicamentos y sueño — local o con ChatGPT.", "paper"),
        ],
        "tablet10": [
            ("01-overview", "Dashboard", "Labs", "100% GRATIS Y CIFRADO", "Organiza análisis, dosis y perfiles", "Importa informes PDF, revisa valores y gestiona a tu familia.", "pine"),
            ("02-ai-and-trends", "AiChat", "Trends", "IA Y SIGNOS VITALES", "Entiende tendencias y prepara citas", "Chatea con tu asistente de salud y sigue tus datos de Health Connect.", "paper"),
        ],
    },
}

THEMES = {
    "pine": (PINE, PINE_LIGHT, MINT, WHITE, MUTED_LIGHT, (28, 92, 92), PINE),
    "paper": (PAPER, (234, 241, 237), PINE, INK, MUTED_DARK, (217, 242, 232), WHITE),
    "mint": (MINT_SOFT, (194, 240, 224), PINE, INK, MUTED_DARK, (171, 232, 211), WHITE),
    "peach": (PEACH_SOFT, (255, 224, 210), PINE, INK, MUTED_DARK, (255, 214, 196), WHITE),
    "lavender": (LAVENDER_SOFT, (226, 219, 255), PINE, INK, MUTED_DARK, (214, 205, 255), WHITE),
}


def load_font(path: Path, size: int) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(str(path), size)


def draw_vertical_gradient(w: int, h: int, top: tuple[int, int, int], bottom: tuple[int, int, int]) -> Image.Image:
    base = Image.new("RGB", (w, h), top)
    draw = ImageDraw.Draw(base)
    for y in range(h):
        t = y / max(1, h - 1)
        r = int(top[0] + (bottom[0] - top[0]) * t)
        g = int(top[1] + (bottom[1] - top[1]) * t)
        b = int(top[2] + (bottom[2] - top[2]) * t)
        draw.line([(0, y), (w, y)], fill=(r, g, b))
    return base


def add_botanical_arcs(canvas: Image.Image, accent: tuple[int, int, int]) -> None:
    w, h = canvas.size
    overlay = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(overlay)
    d.ellipse([int(w * 0.62), int(-h * 0.14), int(w * 1.24), int(h * 0.28)], fill=(*accent, 95))
    d.ellipse([int(-w * 0.26), int(h * 0.68), int(w * 0.42), int(h * 1.15)], fill=(*accent, 80))
    canvas.paste(overlay, (0, 0), overlay)


def prepare_screen(raw_path: Path) -> Image.Image:
    """Load raw S26 screenshot and replace top system status bar with a clean synthetic 9:41 Pine bar."""
    img = Image.open(raw_path).convert("RGB")
    w, h = img.size
    # Replace top 126px system status bar (eliminates personal notification icons and real clock)
    bar_h = int(h * 0.041)
    draw = ImageDraw.Draw(img)
    # Sample header color just below status bar so it blends seamlessly with Pine header
    sample_y = min(h - 1, bar_h + 18)
    header_col = img.getpixel((w // 2, sample_y))
    draw.rectangle([0, 0, w, bar_h], fill=header_col)

    fg = WHITE if (header_col[0] * 0.299 + header_col[1] * 0.587 + header_col[2] * 0.114) < 150 else INK
    time_font = load_font(FONT_SEMIBOLD, max(28, int(w * 0.032)))
    draw.text((int(w * 0.065), int(bar_h * 0.28)), "9:41", font=time_font, fill=fg)

    # Clean minimal signal bars + battery glyph on the right
    bx = int(w * 0.86)
    by = int(bar_h * 0.36)
    bw = int(w * 0.062)
    bh = int(bar_h * 0.34)
    draw.rounded_rectangle([bx, by, bx + bw, by + bh], radius=8, outline=fg, width=4)
    draw.rounded_rectangle([bx + 6, by + 6, bx + bw - 6, by + bh - 6], radius=4, fill=fg)
    draw.rectangle([bx + bw + 2, by + bh // 3, bx + bw + 7, by + (2 * bh) // 3], fill=fg)

    sx = bx - int(w * 0.065)
    for i in range(4):
        bar_w = 8
        bar_top = by + bh - int(bh * (0.35 + 0.21 * i))
        x0 = sx + i * 16
        draw.rounded_rectangle([x0, bar_top, x0 + bar_w, by + bh], radius=3, fill=fg)

    return img


def render_phone_mockup(screen: Image.Image, target_screen_w: int) -> Image.Image:
    """Wrap a prepared screen image inside a sleek dark titanium Android bezel with soft shadow."""
    sw = target_screen_w
    sh = int(sw * (screen.height / screen.width))
    resized = screen.resize((sw, sh), Image.Resampling.LANCZOS)

    bezel = max(14, int(sw * 0.030))
    outer_w = sw + bezel * 2
    outer_h = sh + bezel * 2
    pad = max(36, int(sw * 0.09))
    canvas_w = outer_w + pad * 2
    canvas_h = outer_h + pad * 2

    out = Image.new("RGBA", (canvas_w, canvas_h), (0, 0, 0, 0))

    # Soft drop shadow
    shadow = Image.new("RGBA", (canvas_w, canvas_h), (0, 0, 0, 0))
    sd = ImageDraw.Draw(shadow)
    outer_r = int(outer_w * 0.115)
    sd.rounded_rectangle(
        [pad, pad + int(pad * 0.25), pad + outer_w, pad + outer_h + int(pad * 0.25)],
        radius=outer_r,
        fill=(6, 22, 24, 95),
    )
    shadow = shadow.filter(ImageFilter.GaussianBlur(radius=int(pad * 0.42)))
    out.alpha_composite(shadow)

    # Outer dark titanium frame + subtle metallic rim
    frame = Image.new("RGBA", (canvas_w, canvas_h), (0, 0, 0, 0))
    fd = ImageDraw.Draw(frame)
    fd.rounded_rectangle(
        [pad, pad, pad + outer_w, pad + outer_h],
        radius=outer_r,
        fill=(18, 26, 28, 255),
        outline=(64, 84, 88, 255),
        width=3,
    )
    out.alpha_composite(frame)

    # Rounded screen mask (2x supersampled for crisp anti-aliased corners)
    inner_r = max(16, outer_r - bezel)
    mask_2x = Image.new("L", (sw * 2, sh * 2), 0)
    md = ImageDraw.Draw(mask_2x)
    md.rounded_rectangle([0, 0, sw * 2 - 1, sh * 2 - 1], radius=inner_r * 2, fill=255)
    mask = mask_2x.resize((sw, sh), Image.Resampling.LANCZOS)

    screen_rgba = resized.convert("RGBA")
    out.paste(screen_rgba, (pad + bezel, pad + bezel), mask)

    # Subtle camera punch-hole at top center
    cam_r = max(5, int(sw * 0.014))
    cx = pad + bezel + sw // 2
    cy = pad + bezel + int(sw * 0.036)
    cd = ImageDraw.Draw(out)
    cd.ellipse([cx - cam_r, cy - cam_r, cx + cam_r, cy + cam_r], fill=(10, 14, 16, 235))

    return out


def wrap_text(draw: ImageDraw.ImageDraw, text: str, font: ImageFont.FreeTypeFont, max_w: int) -> list[str]:
    lines: list[str] = []
    for paragraph in text.split("\n"):
        words = paragraph.split()
        if not words:
            lines.append("")
            continue
        cur = words[0]
        for word in words[1:]:
            test = f"{cur} {word}"
            bbox = draw.textbbox((0, 0), test, font=font)
            if (bbox[2] - bbox[0]) <= max_w:
                cur = test
            else:
                lines.append(cur)
                cur = word
        lines.append(cur)
    return lines


def draw_centered_pill(
    canvas: Image.Image,
    y: int,
    text: str,
    font: ImageFont.FreeTypeFont,
    bg: tuple[int, int, int],
    fg: tuple[int, int, int],
) -> int:
    draw = ImageDraw.Draw(canvas)
    bbox = draw.textbbox((0, 0), text, font=font)
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    px, py = 28, 12
    pw, ph = tw + px * 2, th + py * 2
    x0 = (canvas.width - pw) // 2
    draw.rounded_rectangle([x0, y, x0 + pw, y + ph], radius=ph // 2, fill=bg)
    draw.text((x0 + px - bbox[0], y + py - bbox[1]), text, font=font, fill=fg)
    return y + ph


def generate_phone_or_tablet7(
    raw_path: Path,
    out_path: Path,
    size: tuple[int, int],
    badge: str,
    title: str,
    subtitle: str,
    theme_name: str,
) -> None:
    w, h = size
    bg_top, bg_bot, pill_bg, title_fg, sub_fg, arc_col, pill_fg = THEMES[theme_name]
    canvas = draw_vertical_gradient(w, h, bg_top, bg_bot)
    add_botanical_arcs(canvas, arc_col)
    draw = ImageDraw.Draw(canvas)

    pill_font = load_font(FONT_BOLD, 24 if w == 1080 else 26)
    title_font = load_font(FONT_BOLD, 66 if w == 1080 else 72)
    sub_font = load_font(FONT_MEDIUM, 32 if w == 1080 else 34)

    y = 74
    y = draw_centered_pill(canvas, y, badge, pill_font, pill_bg, pill_fg)
    y += 30

    max_text_w = int(w * 0.86)
    title_lines = wrap_text(draw, title, title_font, max_text_w)
    for line in title_lines:
        bbox = draw.textbbox((0, 0), line, font=title_font)
        tw = bbox[2] - bbox[0]
        draw.text(((w - tw) // 2 - bbox[0], y - bbox[1]), line, font=title_font, fill=title_fg)
        y += int(title_font.size * 1.18)

    y += 16
    sub_lines = wrap_text(draw, subtitle, sub_font, max_text_w)
    for line in sub_lines:
        bbox = draw.textbbox((0, 0), line, font=sub_font)
        tw = bbox[2] - bbox[0]
        draw.text(((w - tw) // 2 - bbox[0], y - bbox[1]), line, font=sub_font, fill=sub_fg)
        y += int(sub_font.size * 1.32)

    screen = prepare_screen(raw_path)
    target_sw = int(w * (0.56 if w == 1080 else 0.54))
    mockup = render_phone_mockup(screen, target_sw)
    mx = (w - mockup.width) // 2
    my = max(y + 10, h - mockup.height - 16)
    canvas_rgba = canvas.convert("RGBA")
    canvas_rgba.alpha_composite(mockup, (mx, my))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    canvas_rgba.convert("RGB").save(out_path, "PNG", optimize=True)


def generate_tablet10(
    raw_left: Path,
    raw_right: Path,
    out_path: Path,
    badge: str,
    title: str,
    subtitle: str,
    theme_name: str,
) -> None:
    w, h = 1920, 1200
    bg_top, bg_bot, pill_bg, title_fg, sub_fg, arc_col, pill_fg = THEMES[theme_name]
    canvas = draw_vertical_gradient(w, h, bg_top, bg_bot)
    add_botanical_arcs(canvas, arc_col)
    draw = ImageDraw.Draw(canvas)

    pill_font = load_font(FONT_BOLD, 24)
    title_font = load_font(FONT_BOLD, 66)
    sub_font = load_font(FONT_MEDIUM, 32)

    left_x = 96
    max_left_w = 720
    y = 220

    # Left-aligned pill
    bbox = draw.textbbox((0, 0), badge, font=pill_font)
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    px, py = 26, 12
    draw.rounded_rectangle([left_x, y, left_x + tw + px * 2, y + th + py * 2], radius=(th + py * 2) // 2, fill=pill_bg)
    draw.text((left_x + px - bbox[0], y + py - bbox[1]), badge, font=pill_font, fill=pill_fg)
    y += th + py * 2 + 34

    for line in wrap_text(draw, title, title_font, max_left_w):
        tb = draw.textbbox((0, 0), line, font=title_font)
        draw.text((left_x - tb[0], y - tb[1]), line, font=title_font, fill=title_fg)
        y += int(title_font.size * 1.18)

    y += 22
    for line in wrap_text(draw, subtitle, sub_font, max_left_w):
        sb = draw.textbbox((0, 0), line, font=sub_font)
        draw.text((left_x - sb[0], y - sb[1]), line, font=sub_font, fill=sub_fg)
        y += int(sub_font.size * 1.35)

    # Vezuna wordmark at bottom-left
    mark_path = MARK_DARK_BG_SRC if theme_name == "pine" else MARK_SRC
    mark = Image.open(mark_path).convert("RGBA").resize((52, 52), Image.Resampling.LANCZOS)
    canvas_rgba = canvas.convert("RGBA")
    canvas_rgba.alpha_composite(mark, (left_x, h - 124))
    brand_font = load_font(FONT_BOLD, 34)
    bd = ImageDraw.Draw(canvas_rgba)
    bd.text((left_x + 68, h - 118), "Vezuna", font=brand_font, fill=title_fg)

    # Dual phone showcase on the right
    left_mock = render_phone_mockup(prepare_screen(raw_left), 410)
    right_mock = render_phone_mockup(prepare_screen(raw_right), 410)
    canvas_rgba.alpha_composite(right_mock, (1340, 125))
    canvas_rgba.alpha_composite(left_mock, (900, 60))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    canvas_rgba.convert("RGB").save(out_path, "PNG", optimize=True)


def generate_feature_graphic(
    raw_primary: Path,
    raw_secondary: Path,
    out_path: Path,
    headline: str,
    pill_text: str,
) -> None:
    w, h = 1024, 500
    canvas = draw_vertical_gradient(w, h, PINE, PINE_LIGHT)
    add_botanical_arcs(canvas, (30, 102, 100))
    canvas_rgba = canvas.convert("RGBA")

    # Left column: Vezuna mark + wordmark + headline + pill
    left_x = 54
    mark = Image.open(MARK_DARK_BG_SRC).convert("RGBA").resize((58, 58), Image.Resampling.LANCZOS)
    canvas_rgba.alpha_composite(mark, (left_x, 68))

    d = ImageDraw.Draw(canvas_rgba)
    word_font = load_font(FONT_BOLD, 44)
    d.text((left_x + 74, 72), "Vezuna", font=word_font, fill=WHITE)

    head_font = load_font(FONT_BOLD, 38)
    y = 160
    for line in wrap_text(d, headline, head_font, 470):
        tb = d.textbbox((0, 0), line, font=head_font)
        d.text((left_x - tb[0], y - tb[1]), line, font=head_font, fill=WHITE)
        y += int(head_font.size * 1.24)

    pill_font = load_font(FONT_BOLD, 17)
    pb = d.textbbox((0, 0), pill_text, font=pill_font)
    pw, ph = (pb[2] - pb[0]) + 34, (pb[3] - pb[1]) + 20
    py = 392
    d.rounded_rectangle([left_x, py, left_x + pw, py + ph], radius=ph // 2, fill=MINT)
    d.text((left_x + 17 - pb[0], py + 10 - pb[1]), pill_text, font=pill_font, fill=PINE)

    # Right column: two overlapping sleek phone mockups
    back_mock = render_phone_mockup(prepare_screen(raw_secondary), 192).rotate(-7, resample=Image.Resampling.BICUBIC, expand=True)
    front_mock = render_phone_mockup(prepare_screen(raw_primary), 215)
    canvas_rgba.alpha_composite(back_mock, (748, 52))
    canvas_rgba.alpha_composite(front_mock, (558, 26))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    canvas_rgba.convert("RGB").save(out_path, "PNG", optimize=True)


def verify_asset(path: Path, expected_size: tuple[int, int], max_mb: float, require_rgb: bool = True) -> None:
    assert path.exists(), f"Missing asset: {path}"
    size_mb = path.stat().st_size / (1024 * 1024)
    assert size_mb <= max_mb, f"Asset too large ({size_mb:.2f} MB > {max_mb} MB): {path}"
    with Image.open(path) as im:
        assert im.size == expected_size, f"Bad size {im.size} != {expected_size}: {path}"
        if require_rgb:
            assert im.mode == "RGB", f"Expected 24-bit RGB, got {im.mode}: {path}"


def main() -> int:
    if len(sys.argv) != 3:
        print("Usage: generate_play_store_assets.py <raw-dir> <out-dir>", file=sys.stderr)
        return 2
    raw_dir = Path(sys.argv[1])
    out_dir = Path(sys.argv[2])
    out_dir.mkdir(parents=True, exist_ok=True)

    # 1. App Icon (512x512)
    icon_out = out_dir / "icon-512x512.png"
    Image.open(ICON_SRC).convert("RGBA").resize((512, 512), Image.Resampling.LANCZOS).save(icon_out, "PNG", optimize=True)
    verify_asset(icon_out, (512, 512), max_mb=1.0, require_rgb=False)
    generated = [icon_out]

    # 2. Localized Feature Graphics, Phone Screenshots, and 7-in / 10-in Tablet Screenshots
    for locale, spec in LOCALES.items():
        loc_raw = raw_dir / locale
        loc_out = out_dir / locale

        fg_out = loc_out / "feature-graphic-1024x500.png"
        generate_feature_graphic(
            loc_raw / "Dashboard.png",
            loc_raw / "AiChat.png",
            fg_out,
            spec["feature_headline"],
            spec["feature_pill"],
        )
        verify_asset(fg_out, (1024, 500), max_mb=15.0, require_rgb=True)
        generated.append(fg_out)

        for slug, route, badge, title, subtitle, theme in spec["phone"]:
            out_path = loc_out / "phone" / f"{slug}.png"
            generate_phone_or_tablet7(loc_raw / f"{route}.png", out_path, (1080, 1920), badge, title, subtitle, theme)
            verify_asset(out_path, (1080, 1920), max_mb=8.0, require_rgb=True)
            generated.append(out_path)

        for slug, route, badge, title, subtitle, theme in spec["tablet7"]:
            out_path = loc_out / "tablet-7in" / f"{slug}.png"
            generate_phone_or_tablet7(loc_raw / f"{route}.png", out_path, (1200, 1920), badge, title, subtitle, theme)
            verify_asset(out_path, (1200, 1920), max_mb=8.0, require_rgb=True)
            generated.append(out_path)

        for slug, r_left, r_right, badge, title, subtitle, theme in spec["tablet10"]:
            out_path = loc_out / "tablet-10in" / f"{slug}.png"
            generate_tablet10(loc_raw / f"{r_left}.png", loc_raw / f"{r_right}.png", out_path, badge, title, subtitle, theme)
            verify_asset(out_path, (1920, 1200), max_mb=8.0, require_rgb=True)
            generated.append(out_path)

    print(f"PLAY_STORE_ASSETS_VERIFIED count={len(generated)} out={out_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
