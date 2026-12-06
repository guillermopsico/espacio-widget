package ar.t1000.espacio;

import android.app.ActivityManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.widget.RemoteViews;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.Locale;

/**
 * Widget de inicio estilo cyberpunk: fondo transparente, tipografía
 * monoespaciada con glow, colores neón (cyan / magenta / violeta). Tres barras
 * horizontales (almacenamiento interno, RAM y swap/zram) con GB libres y %
 * usado. Sin permisos especiales ni anuncios. Tocar el widget lo actualiza.
 */
public class StorageWidget extends AppWidgetProvider {

    static final String ACTION_REFRESH = "ar.t1000.espacio.REFRESH";

    // Paleta cyberpunk (neón)
    private static final int CYAN    = Color.parseColor("#00E5FF");
    private static final int MAGENTA = Color.parseColor("#FF2BD6");
    private static final int VIOLET  = Color.parseColor("#B14BFF");
    private static final int REDNEON = Color.parseColor("#FF1744");

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) render(ctx, mgr, id);
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        super.onReceive(ctx, intent);
        if (ACTION_REFRESH.equals(intent.getAction())) {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, StorageWidget.class));
            for (int id : ids) render(ctx, mgr, id);
        }
    }

    private void render(Context ctx, AppWidgetManager mgr, int id) {
        long[] st = storage();
        long[] ra = ram(ctx);
        long[] sw = swap();

        Bitmap bmp = draw(st, ra, sw);

        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget);
        rv.setImageViewBitmap(R.id.img, bmp);

        Intent i = new Intent(ctx, StorageWidget.class);
        i.setAction(ACTION_REFRESH);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 0, i, flags);
        rv.setOnClickPendingIntent(R.id.img, pi);

        mgr.updateAppWidget(id, rv);
    }

    // ------------------- lecturas (sin permisos) -------------------

    /** {usado, total} del almacenamiento interno (partición de datos). */
    private long[] storage() {
        StatFs s = new StatFs(Environment.getDataDirectory().getPath());
        long total = s.getTotalBytes();
        long free = s.getAvailableBytes();
        return new long[]{total - free, total};
    }

    /** {usado, total} de RAM. */
    private long[] ram(Context ctx) {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return new long[]{mi.totalMem - mi.availMem, mi.totalMem};
    }

    /** {usado, total} de swap/zram, leyendo /proc/meminfo (world-readable). */
    private long[] swap() {
        long total = 0, free = 0;
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("SwapTotal:")) total = kb(line);
                else if (line.startsWith("SwapFree:")) free = kb(line);
            }
        } catch (Exception ignored) {
        }
        return new long[]{total - free, total};
    }

    private long kb(String line) {
        try {
            String[] p = line.trim().split("\\s+");
            return Long.parseLong(p[1]) * 1024L; // kB -> bytes
        } catch (Exception e) {
            return 0;
        }
    }

    // ------------------- dibujo (transparente + neón) -------------------

    /** Paint neón: monoespaciado + glow del mismo color. */
    private Paint neon(float size, int color, boolean bold) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setTextSize(size);
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, bold ? Typeface.BOLD : Typeface.NORMAL));
        p.setShadowLayer(9f, 0, 0, color); // resplandor
        return p;
    }

    private Bitmap draw(long[] st, long[] ra, long[] sw) {
        final int W = 600, H = 440;
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        // Fondo transparente: no se dibuja ninguna tarjeta.

        c.drawText("// ESPACIO", 40, 56, neon(26, MAGENTA, true));

        float y = 108;
        y = bar(c, "ALMACENAMIENTO", st[0], st[1], y, W);
        y = bar(c, "RAM", ra[0], ra[1], y, W);
        if (sw[1] > 0) {
            bar(c, "SWAP / ZRAM", sw[0], sw[1], y, W);
        } else {
            c.drawText("SWAP / ZRAM: N/A", 40, y + 10, neon(26, VIOLET, false));
        }
        return bmp;
    }

    /** Dibuja una barra y devuelve la Y donde sigue la próxima. */
    private float bar(Canvas c, String label, long used, long total, float y, int W) {
        final float left = 40, right = W - 40;
        float frac = total > 0 ? (float) used / total : 0f;
        if (frac < 0) frac = 0;
        if (frac > 1) frac = 1;

        int fc = fillColor(frac);

        c.drawText(label, left, y, neon(28, CYAN, true));

        Paint pct = neon(28, fc, true);
        pct.setTextAlign(Paint.Align.RIGHT);
        c.drawText(Math.round(frac * 100) + "%", right, y, pct);

        float top = y + 16, h = 24, bot = top + h;

        // Riel: contorno tenue translúcido (cyan)
        Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        track.setStyle(Paint.Style.FILL);
        track.setColor(Color.argb(45, 0, 229, 255));
        c.drawRoundRect(new RectF(left, top, right, bot), 12, 12, track);

        // Relleno neón con glow
        float fillRight = left + (right - left) * frac;
        if (frac > 0 && fillRight < left + 24) fillRight = left + 24;
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(fc);
        fill.setShadowLayer(14f, 0, 0, fc);
        c.drawRoundRect(new RectF(left, top, fillRight, bot), 12, 12, fill);

        // Borde fino del riel para que se lea sobre cualquier fondo
        Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(2f);
        edge.setColor(Color.argb(120, 0, 229, 255));
        c.drawRoundRect(new RectF(left, top, right, bot), 12, 12, edge);

        c.drawText(gb(total - used) + " LIBRES / " + gb(total), left, bot + 32, neon(24, VIOLET, false));

        return bot + 32 + 42;
    }

    private int fillColor(float frac) {
        if (frac >= 0.90f) return REDNEON; // rojo neón
        if (frac >= 0.75f) return MAGENTA; // magenta
        return CYAN;                       // cyan
    }

    static String gb(long bytes) {
        double g = bytes / 1073741824.0;
        if (g >= 10) return String.format(Locale.US, "%.0f GB", g);
        return String.format(Locale.US, "%.1f GB", g);
    }
}
