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
 * Widget de inicio: tres barras horizontales (almacenamiento interno, RAM y
 * swap/zram) con GB libres y % usado. Sin permisos especiales ni anuncios.
 * Tocar el widget lo actualiza al instante.
 */
public class StorageWidget extends AppWidgetProvider {

    static final String ACTION_REFRESH = "ar.t1000.espacio.REFRESH";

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

    // ------------------- dibujo -------------------

    private Bitmap draw(long[] st, long[] ra, long[] sw) {
        final int W = 600, H = 440;
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);

        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(Color.parseColor("#1C1C1E"));
        c.drawRoundRect(new RectF(0, 0, W, H), 36, 36, bg);

        Paint head = new Paint(Paint.ANTI_ALIAS_FLAG);
        head.setColor(Color.parseColor("#8E8E93"));
        head.setTextSize(26);
        head.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        c.drawText("ESPACIO", 40, 56, head);

        float y = 104;
        y = bar(c, "Almacenamiento", st[0], st[1], y, W);
        y = bar(c, "RAM", ra[0], ra[1], y, W);
        if (sw[1] > 0) {
            bar(c, "Swap / zram", sw[0], sw[1], y, W);
        } else {
            Paint none = new Paint(Paint.ANTI_ALIAS_FLAG);
            none.setColor(Color.parseColor("#636366"));
            none.setTextSize(26);
            c.drawText("Swap / zram: no disponible", 40, y + 10, none);
        }
        return bmp;
    }

    /** Dibuja una barra y devuelve la Y donde sigue la próxima. */
    private float bar(Canvas c, String label, long used, long total, float y, int W) {
        final float left = 40, right = W - 40;
        float frac = total > 0 ? (float) used / total : 0f;
        if (frac < 0) frac = 0;
        if (frac > 1) frac = 1;

        Paint lab = new Paint(Paint.ANTI_ALIAS_FLAG);
        lab.setColor(Color.WHITE);
        lab.setTextSize(28);
        lab.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        c.drawText(label, left, y, lab);

        Paint pct = new Paint(Paint.ANTI_ALIAS_FLAG);
        pct.setColor(Color.parseColor("#8E8E93"));
        pct.setTextSize(28);
        pct.setTextAlign(Paint.Align.RIGHT);
        c.drawText(Math.round(frac * 100) + "%", right, y, pct);

        float top = y + 16, h = 28, bot = top + h;
        Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        track.setColor(Color.parseColor("#3A3A3C"));
        c.drawRoundRect(new RectF(left, top, right, bot), 14, 14, track);

        float fillRight = left + (right - left) * frac;
        if (frac > 0 && fillRight < left + 28) fillRight = left + 28; // mínimo visible
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(colorFor(frac));
        c.drawRoundRect(new RectF(left, top, fillRight, bot), 14, 14, fill);

        Paint det = new Paint(Paint.ANTI_ALIAS_FLAG);
        det.setColor(Color.parseColor("#AEAEB2"));
        det.setTextSize(24);
        c.drawText(gb(total - used) + " libres de " + gb(total), left, bot + 32, det);

        return bot + 32 + 42;
    }

    private int colorFor(float frac) {
        if (frac >= 0.90f) return Color.parseColor("#FF453A"); // rojo
        if (frac >= 0.75f) return Color.parseColor("#FF9F0A"); // naranja
        return Color.parseColor("#30D158");                    // verde
    }

    static String gb(long bytes) {
        double g = bytes / 1073741824.0;
        if (g >= 10) return String.format(Locale.US, "%.0f GB", g);
        return String.format(Locale.US, "%.1f GB", g);
    }
}
