package com.unlimitade.sumonarif;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/**
 * Small drawn icons for EVERY button in the app (user order 2026-12-08:
 * "اي حاجة بي ايقونتها ما على الخدمات فقط" — everything gets its icon,
 * not just the services).
 *
 * Real brand icons (Facebook/WhatsApp/Instagram/Gmail) come from
 * the bundled PNG drawables via UiKit.brandIcon. Everything else is a
 * simple clear line glyph drawn here on a Canvas — no emoji, no fake
 * text glyphs, tinted to the caller's color so it stays visible on
 * light and dark buttons alike.
 *
 * Glyphs are drawn in a 0..100 coordinate space, scaled to the
 * requested dp size. Keep them geometric and simple: at 14-16dp only
 * bold simple shapes read.
 *
 * Audit 2026-12-10 (6.1.4, professional-icons order): 33 kinds are
 * used across the app and ALL are defined here — no button falls back
 * to the fallback dot. Text-only action buttons found in the audit
 * (Check: search/doc/save; WhatsApp Tools: refresh/gear/search/globe)
 * got icons. Deliberate text-only exceptions: range chips (their icon
 * is the country FLAG, per his order) and the HTTP/SOCKS5 segmented
 * selector (a radio-style choice, not an action button).
 */
public final class Icons {

    private Icons() {}

    /** Drawn glyph as a bounded drawable, tinted to {@code color}. */
    public static Drawable drawable(Context ctx, String kind, int color,
                                    int sizeDp) {
        int px = Math.max(8, Math.round(sizeDp
                * ctx.getResources().getDisplayMetrics().density));
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, px / 11f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        draw(c, kind == null ? "" : kind, px, p);
        BitmapDrawable d = new BitmapDrawable(ctx.getResources(), b);
        d.setBounds(0, 0, px, px);
        return d;
    }

    /** 6.1.22 — REAL COLORED icons: every drawn kind has its own
     *  signature color (professional, like the real brand PNGs).
     *  UiKit.setIcon maps the theme INK to this color; pure white
     *  (selected / blue buttons) and explicit colors pass through
     *  unchanged.
     *  6.1.24 — NO gray/slate icons left anywhere (his order
     *  2026-12-11: "اي حاجة اي اقونه ملونه وحقيقيه" — every icon
     *  colored and real, no exceptions): the old slate group
     *  (back/gear/menu/grid/copy/lock) and the dark-slate console
     *  each got a vivid signature color. */
    public static int realColor(String kind) {
        if (kind == null) return 0xFF2563EB;
        if ("back".equals(kind)) {
            return 0xFF2563EB; // blue
        } else if ("gear".equals(kind)) {
            return 0xFF7C3AED; // violet
        } else if ("menu".equals(kind)) {
            return 0xFFDB2777; // pink
        } else if ("grid".equals(kind)) {
            return 0xFF0D9488; // teal
        } else if ("copy".equals(kind)) {
            return 0xFF0EA5E9; // sky
        } else if ("lock".equals(kind)) {
            return 0xFFDC2626; // red
        } else if ("eye".equals(kind) || "watch".equals(kind)
                || "refresh".equals(kind) || "globe".equals(kind)
                || "download".equals(kind) || "upload".equals(kind)
                || "chat".equals(kind) || "send".equals(kind)) {
            return 0xFF0EA5E9; // sky
        } else if ("link".equals(kind) || "list".equals(kind)
                || "search".equals(kind) || "doc".equals(kind)
                || "sheet".equals(kind) || "info".equals(kind)) {
            return 0xFF2563EB; // blue
        } else if ("monitor".equals(kind)) {
            return 0xFF4F46E5; // indigo
        } else if ("key".equals(kind) || "cookie".equals(kind)
                || "clock".equals(kind) || "history".equals(kind)
                || "bell".equals(kind)) {
            return 0xFFD97706; // amber
        } else if ("edit".equals(kind) || "phone".equals(kind)
                || "play".equals(kind) || "shield".equals(kind)
                || "save".equals(kind) || "check".equals(kind)
                || "plus".equals(kind) || "signal".equals(kind)
                || "wifi".equals(kind)) {
            return 0xFF16A34A; // green
        } else if ("home".equals(kind)) {
            return 0xFF0D9488; // teal
        } else if ("broom".equals(kind) || "trash".equals(kind)
                || "close".equals(kind) || "stop".equals(kind)
                || "power".equals(kind)) {
            return 0xFFDC2626; // red
        } else if ("hash".equals(kind) || "swap".equals(kind)
                || "robot".equals(kind) || "camera".equals(kind)
                || "image".equals(kind)) {
            return 0xFF7C3AED; // violet
        } else if ("mail".equals(kind)) {
            return 0xFFEA4335; // red (mail)
        } else if ("user".equals(kind)) {
            return 0xFF0891B2; // cyan
        } else if ("console".equals(kind)) {
            return 0xFF4F46E5; // indigo
        } else if ("calendar".equals(kind) || "theme".equals(kind)) {
            return 0xFFDB2777; // pink
        } else if ("star".equals(kind)) {
            return 0xFFF59E0B; // amber star
        }
        return 0xFF2563EB; // blue default — never gray
    }

    private static float u(int s) {
        return s / 100f;
    }

    private static void line(Canvas c, float x1, float y1, float x2,
                             float y2, Paint p, float u) {
        c.drawLine(x1 * u, y1 * u, x2 * u, y2 * u, p);
    }

    private static void circle(Canvas c, float cx, float cy, float r,
                               Paint p, float u) {
        c.drawCircle(cx * u, cy * u, r * u, p);
    }

    private static void dot(Canvas c, float cx, float cy, float r,
                            Paint p, float u) {
        Paint f = new Paint(p);
        f.setStyle(Paint.Style.FILL);
        c.drawCircle(cx * u, cy * u, r * u, f);
    }

    private static void rrect(Canvas c, float l, float t, float r,
                              float b, float rad, Paint p, float u) {
        c.drawRoundRect(new RectF(l * u, t * u, r * u, b * u),
                rad * u, rad * u, p);
    }

    private static void fillRect(Canvas c, float l, float t, float r,
                                 float b, Paint p, float u) {
        Paint f = new Paint(p);
        f.setStyle(Paint.Style.FILL);
        c.drawRect(new RectF(l * u, t * u, r * u, b * u), f);
    }

    private static void draw(Canvas c, String kind, int s, Paint p) {
        float u = u(s);
        if ("phone".equals(kind)) {
            rrect(c, 28, 12, 72, 88, 10, p, u);
            line(c, 42, 22, 58, 22, p, u);
            dot(c, 50, 76, 3, p, u);
        } else if ("copy".equals(kind)) {
            rrect(c, 38, 12, 88, 62, 6, p, u);
            rrect(c, 12, 38, 62, 88, 6, p, u);
        } else if ("trash".equals(kind)) {
            line(c, 22, 30, 78, 30, p, u);
            line(c, 42, 20, 58, 20, p, u);
            line(c, 50, 20, 50, 30, p, u);
            line(c, 34, 30, 40, 86, p, u);
            line(c, 66, 30, 60, 86, p, u);
            line(c, 40, 86, 60, 86, p, u);
            line(c, 46, 44, 47, 74, p, u);
            line(c, 54, 44, 53, 74, p, u);
        } else if ("refresh".equals(kind)) {
            RectF o = new RectF(18 * u, 18 * u, 82 * u, 82 * u);
            c.drawArc(o, -90, 270, false, p);
            line(c, 18, 50, 10, 40, p, u);
            line(c, 18, 50, 26, 40, p, u);
        } else if ("shield".equals(kind)) {
            Path sh = new Path();
            sh.moveTo(50 * u, 12 * u);
            sh.lineTo(84 * u, 24 * u);
            sh.lineTo(84 * u, 56 * u);
            sh.quadTo(84 * u, 80 * u, 50 * u, 88 * u);
            sh.quadTo(16 * u, 80 * u, 16 * u, 56 * u);
            sh.lineTo(16 * u, 24 * u);
            sh.close();
            c.drawPath(sh, p);
            line(c, 38, 50, 47, 59, p, u);
            line(c, 47, 59, 64, 38, p, u);
        } else if ("robot".equals(kind)) {
            rrect(c, 22, 34, 78, 82, 10, p, u);
            line(c, 50, 34, 50, 20, p, u);
            dot(c, 50, 16, 3, p, u);
            dot(c, 38, 54, 3.5f, p, u);
            dot(c, 62, 54, 3.5f, p, u);
            line(c, 40, 70, 60, 70, p, u);
        } else if ("hash".equals(kind)) {
            line(c, 38, 14, 34, 86, p, u);
            line(c, 62, 14, 58, 86, p, u);
            line(c, 14, 38, 86, 34, p, u);
            line(c, 14, 62, 86, 58, p, u);
        } else if ("signal".equals(kind)) {
            fillRect(c, 16, 64, 28, 84, p, u);
            fillRect(c, 34, 52, 46, 84, p, u);
            fillRect(c, 52, 40, 64, 84, p, u);
            fillRect(c, 70, 28, 82, 84, p, u);
        } else if ("grid".equals(kind)) {
            rrect(c, 16, 16, 44, 44, 6, p, u);
            rrect(c, 56, 16, 84, 44, 6, p, u);
            rrect(c, 16, 56, 44, 84, 6, p, u);
            rrect(c, 56, 56, 84, 84, 6, p, u);
        } else if ("clock".equals(kind) || "history".equals(kind)) {
            circle(c, 50, 50, 34, p, u);
            line(c, 50, 50, 50, 28, p, u);
            line(c, 50, 50, 66, 58, p, u);
        } else if ("mail".equals(kind)) {
            rrect(c, 14, 26, 86, 74, 6, p, u);
            line(c, 14, 28, 50, 56, p, u);
            line(c, 86, 28, 50, 56, p, u);
        } else if ("menu".equals(kind)) {
            dot(c, 50, 20, 4, p, u);
            dot(c, 50, 50, 4, p, u);
            dot(c, 50, 80, 4, p, u);
        } else if ("broom".equals(kind)) {
            line(c, 70, 12, 34, 52, p, u);
            line(c, 34, 52, 16, 74, p, u);
            line(c, 34, 52, 30, 84, p, u);
            line(c, 34, 52, 48, 84, p, u);
        } else if ("close".equals(kind)) {
            line(c, 28, 28, 72, 72, p, u);
            line(c, 72, 28, 28, 72, p, u);
        } else if ("key".equals(kind)) {
            circle(c, 32, 50, 16, p, u);
            line(c, 48, 50, 82, 50, p, u);
            line(c, 64, 50, 64, 64, p, u);
            line(c, 76, 50, 76, 60, p, u);
        } else if ("user".equals(kind)) {
            circle(c, 50, 34, 16, p, u);
            RectF o = new RectF(18 * u, 60 * u, 82 * u, 106 * u);
            c.drawArc(o, 180, 180, false, p);
        } else if ("gear".equals(kind)) {
            circle(c, 50, 50, 20, p, u);
            for (int k = 0; k < 8; k++) {
                double a = Math.toRadians(k * 45);
                float dx = (float) Math.cos(a);
                float dy = (float) Math.sin(a);
                line(c, 50 + dx * 26, 50 + dy * 26,
                        50 + dx * 36, 50 + dy * 36, p, u);
            }
        } else if ("list".equals(kind)) {
            dot(c, 24, 26, 3, p, u);
            dot(c, 24, 50, 3, p, u);
            dot(c, 24, 74, 3, p, u);
            line(c, 38, 26, 80, 26, p, u);
            line(c, 38, 50, 80, 50, p, u);
            line(c, 38, 74, 80, 74, p, u);
        } else if ("back".equals(kind)) {
            line(c, 32, 50, 76, 50, p, u);
            line(c, 32, 50, 54, 28, p, u);
            line(c, 32, 50, 54, 72, p, u);
        } else if ("send".equals(kind)) {
            Path pl = new Path();
            pl.moveTo(16 * u, 52 * u);
            pl.lineTo(84 * u, 18 * u);
            pl.lineTo(68 * u, 84 * u);
            pl.lineTo(50 * u, 62 * u);
            pl.close();
            c.drawPath(pl, p);
            line(c, 50, 62, 84, 18, p, u);
        } else if ("play".equals(kind)) {
            Path t = new Path();
            t.moveTo(32 * u, 20 * u);
            t.lineTo(32 * u, 80 * u);
            t.lineTo(78 * u, 50 * u);
            t.close();
            Paint f = new Paint(p);
            f.setStyle(Paint.Style.FILL);
            c.drawPath(t, f);
        } else if ("stop".equals(kind)) {
            fillRect(c, 28, 28, 72, 72, p, u);
        } else if ("eye".equals(kind) || "watch".equals(kind)) {
            c.drawOval(new RectF(14 * u, 34 * u, 86 * u, 66 * u), p);
            circle(c, 50, 50, 10, p, u);
            dot(c, 50, 50, 4, p, u);
        } else if ("globe".equals(kind)) {
            circle(c, 50, 50, 34, p, u);
            c.drawOval(new RectF(32 * u, 16 * u, 68 * u, 84 * u), p);
            line(c, 16, 50, 84, 50, p, u);
        } else if ("monitor".equals(kind)) {
            // 6.1.18: desktop computer — screen, stand, base. The
            // PC (desktop mode) button must show a computer, not a
            // globe.
            rrect(c, 18, 14, 82, 62, 4, p, u);
            line(c, 50, 62, 50, 76, p, u);
            line(c, 32, 76, 68, 76, p, u);
        } else if ("check".equals(kind)) {
            line(c, 24, 52, 42, 70, p, u);
            line(c, 42, 70, 78, 30, p, u);
        } else if ("plus".equals(kind)) {
            line(c, 50, 20, 50, 80, p, u);
            line(c, 20, 50, 80, 50, p, u);
        } else if ("search".equals(kind)) {
            circle(c, 42, 42, 24, p, u);
            line(c, 60, 60, 82, 82, p, u);
        } else if ("star".equals(kind)) {
            Path st = new Path();
            for (int k = 0; k < 10; k++) {
                double a = Math.toRadians(-90 + k * 36);
                float r = (k % 2 == 0) ? 36 : 15;
                float x = 50 + (float) Math.cos(a) * r;
                float y = 50 + (float) Math.sin(a) * r;
                if (k == 0) st.moveTo(x * u, y * u);
                else st.lineTo(x * u, y * u);
            }
            st.close();
            c.drawPath(st, p);
        } else if ("calendar".equals(kind)) {
            rrect(c, 16, 22, 84, 84, 6, p, u);
            line(c, 16, 36, 84, 36, p, u);
            line(c, 32, 12, 32, 28, p, u);
            line(c, 68, 12, 68, 28, p, u);
            line(c, 30, 52, 46, 52, p, u);
            line(c, 30, 66, 58, 66, p, u);
        } else if ("download".equals(kind)) {
            line(c, 50, 18, 50, 60, p, u);
            line(c, 50, 60, 34, 44, p, u);
            line(c, 50, 60, 66, 44, p, u);
            line(c, 20, 60, 20, 80, p, u);
            line(c, 20, 80, 80, 80, p, u);
            line(c, 80, 80, 80, 60, p, u);
        } else if ("upload".equals(kind)) {
            line(c, 50, 62, 50, 20, p, u);
            line(c, 50, 20, 34, 36, p, u);
            line(c, 50, 20, 66, 36, p, u);
            line(c, 20, 60, 20, 80, p, u);
            line(c, 20, 80, 80, 80, p, u);
            line(c, 80, 80, 80, 60, p, u);
        } else if ("info".equals(kind)) {
            circle(c, 50, 50, 34, p, u);
            dot(c, 50, 34, 3.5f, p, u);
            line(c, 50, 46, 50, 70, p, u);
        } else if ("edit".equals(kind)) {
            c.save();
            c.rotate(45, 50 * u, 50 * u);
            rrect(c, 42, 16, 58, 74, 4, p, u);
            line(c, 42, 74, 50, 86, p, u);
            line(c, 58, 74, 50, 86, p, u);
            c.restore();
        } else if ("camera".equals(kind)) {
            rrect(c, 14, 32, 86, 76, 8, p, u);
            line(c, 38, 32, 44, 20, p, u);
            line(c, 44, 20, 60, 20, p, u);
            line(c, 60, 20, 64, 32, p, u);
            circle(c, 50, 54, 14, p, u);
            dot(c, 50, 54, 4, p, u);
        } else if ("cookie".equals(kind)) {
            // 6.1.24: a REAL cookie — filled golden-brown body with
            // darker chocolate chips. The old outline circle + dots
            // read as a plain circle at 11dp.
            Paint f = new Paint(p);
            f.setStyle(Paint.Style.FILL);
            c.drawCircle(50 * u, 50 * u, 34 * u, f);
            int col = p.getColor();
            int dark = android.graphics.Color.rgb(
                    (int) (android.graphics.Color.red(col) * 0.55),
                    (int) (android.graphics.Color.green(col) * 0.55),
                    (int) (android.graphics.Color.blue(col) * 0.55));
            Paint d = new Paint(p);
            d.setStyle(Paint.Style.FILL);
            d.setColor(dark);
            c.drawCircle(38 * u, 42 * u, 4 * u, d);
            c.drawCircle(58 * u, 36 * u, 3.5f * u, d);
            c.drawCircle(62 * u, 60 * u, 4 * u, d);
            c.drawCircle(40 * u, 62 * u, 3.5f * u, d);
            c.drawCircle(52 * u, 52 * u, 3 * u, d);
        } else if ("link".equals(kind)) {
            rrect(c, 12, 38, 56, 62, 10, p, u);
            rrect(c, 44, 38, 88, 62, 10, p, u);
        } else if ("bell".equals(kind)) {
            Path b = new Path();
            b.moveTo(28 * u, 72 * u);
            b.lineTo(28 * u, 52 * u);
            b.quadTo(28 * u, 20 * u, 50 * u, 20 * u);
            b.quadTo(72 * u, 20 * u, 72 * u, 52 * u);
            b.lineTo(72 * u, 72 * u);
            b.close();
            c.drawPath(b, p);
            line(c, 22, 72, 78, 72, p, u);
            dot(c, 50, 82, 4, p, u);
        } else if ("home".equals(kind)) {
            Path h = new Path();
            h.moveTo(50 * u, 14 * u);
            h.lineTo(84 * u, 44 * u);
            h.lineTo(84 * u, 82 * u);
            h.lineTo(16 * u, 82 * u);
            h.lineTo(16 * u, 44 * u);
            h.close();
            c.drawPath(h, p);
            line(c, 42, 82, 42, 62, p, u);
            line(c, 58, 82, 58, 62, p, u);
            line(c, 42, 62, 58, 62, p, u);
        } else if ("chat".equals(kind)) {
            rrect(c, 14, 20, 86, 66, 10, p, u);
            line(c, 28, 66, 22, 84, p, u);
            line(c, 22, 84, 40, 66, p, u);
            dot(c, 34, 43, 3, p, u);
            dot(c, 50, 43, 3, p, u);
            dot(c, 66, 43, 3, p, u);
        } else if ("sheet".equals(kind)) {
            rrect(c, 20, 14, 80, 86, 4, p, u);
            line(c, 62, 14, 62, 32, p, u);
            line(c, 62, 32, 80, 32, p, u);
            line(c, 20, 48, 80, 48, p, u);
            line(c, 48, 48, 48, 86, p, u);
        } else if ("lock".equals(kind)) {
            RectF o = new RectF(32 * u, 14 * u, 68 * u, 52 * u);
            c.drawArc(o, 180, 180, false, p);
            rrect(c, 24, 48, 76, 84, 6, p, u);
            dot(c, 50, 64, 4, p, u);
        } else if ("theme".equals(kind)) {
            circle(c, 50, 50, 34, p, u);
            Path half = new Path();
            half.moveTo(50 * u, 16 * u);
            half.arcTo(new RectF(16 * u, 16 * u, 84 * u, 84 * u),
                    -90, 180);
            half.close();
            Paint f = new Paint(p);
            f.setStyle(Paint.Style.FILL);
            c.drawPath(half, f);
        } else if ("swap".equals(kind)) {
            line(c, 20, 36, 72, 36, p, u);
            line(c, 72, 36, 58, 26, p, u);
            line(c, 72, 36, 58, 46, p, u);
            line(c, 80, 64, 28, 64, p, u);
            line(c, 28, 64, 42, 54, p, u);
            line(c, 28, 64, 42, 74, p, u);
        } else if ("console".equals(kind)) {
            rrect(c, 14, 22, 86, 78, 6, p, u);
            line(c, 28, 42, 40, 52, p, u);
            line(c, 40, 52, 28, 62, p, u);
            line(c, 48, 64, 66, 64, p, u);
        } else if ("image".equals(kind)) {
            rrect(c, 14, 20, 86, 80, 6, p, u);
            dot(c, 32, 36, 4, p, u);
            line(c, 16, 76, 40, 50, p, u);
            line(c, 40, 50, 56, 66, p, u);
            line(c, 56, 66, 68, 54, p, u);
            line(c, 68, 54, 84, 76, p, u);
        } else if ("doc".equals(kind)) {
            rrect(c, 22, 14, 74, 86, 4, p, u);
            line(c, 58, 14, 58, 30, p, u);
            line(c, 58, 30, 74, 30, p, u);
            line(c, 32, 48, 64, 48, p, u);
            line(c, 32, 62, 64, 62, p, u);
            line(c, 32, 74, 54, 74, p, u);
        } else if ("save".equals(kind)) {
            rrect(c, 18, 18, 82, 82, 6, p, u);
            rrect(c, 34, 18, 66, 36, 2, p, u);
            rrect(c, 32, 52, 68, 82, 2, p, u);
        } else if ("power".equals(kind)) {
            RectF o = new RectF(22 * u, 22 * u, 78 * u, 82 * u);
            c.drawArc(o, -60, 300, false, p);
            line(c, 50, 12, 50, 44, p, u);
        } else if ("wifi".equals(kind)) {
            for (int r = 0; r < 3; r++) {
                int rad = 20 + r * 14;
                RectF o = new RectF((50 - rad) * u, (88 - rad) * u,
                        (50 + rad) * u, (88 + rad) * u);
                c.drawArc(o, 225, 90, false, p);
            }
            dot(c, 50, 80, 4, p, u);
        } else {
            // Unknown kind: small filled dot — never blank, never a crash.
            dot(c, 50, 50, 8, p, u);
        }
    }
}
