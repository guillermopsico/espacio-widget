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
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.widget.RemoteViews;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Locale;

/**
 * Widget de inicio estilo cyberpunk: fondo transparente, tipografía
 * monoespaciada con glow, colores neón (cyan / magenta / violeta).
 *
 * Izquierda: tres barras horizontales (almacenamiento interno, RAM, swap/zram).
 * Derecha : dos orbes esféricos (CPU y GPU) con % de uso real.
 *
 * El % de CPU/GPU no lo puede leer una app sin permisos (SELinux niega
 * /proc/stat y /sys/kernel/gpu/gpu_busy a untrusted_app): lo provee el daemon
 * espacio-stats por el bridge adb-local (uid shell). Como la app es debuggable,
 * el daemon escribe con `run-as` en el dir INTERNO de la app
 * (getFilesDir()/stats.txt), que la app siempre lee. Se usa el interno y no el
 * externo porque untrusted_app no "ve" por FUSE un archivo que dejó el shell en
 * getExternalFilesDir(). Si el archivo falta o está viejo: "--" atenuado.
 *
 * Sin anuncios ni red. Tocar el widget lo actualiza.
 */
public class StorageWidget extends AppWidgetProvider {

    static final String ACTION_REFRESH = "ar.t1000.espacio.REFRESH";

    // Paleta cyberpunk (neón)
    private static final int CYAN    = Color.parseColor("#00E5FF");
    private static final int MAGENTA = Color.parseColor("#FF2BD6");
    private static final int VIOLET  = Color.parseColor("#B14BFF");
    private static final int REDNEON = Color.parseColor("#FF1744");
    private static final int DIM     = Color.argb(150, 120, 120, 140);

    // stats.txt se considera fresco si tiene menos de este tiempo (seg)
    private static final long STALE_S = 90;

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
        int[]  cg = cpuGpu(ctx); // {cpu%, gpu%, fresh(1/0)}

        Bitmap bmp = draw(st, ra, sw, cg);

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

    /**
     * {cpu%, gpu%, fresh} leído de getFilesDir()/stats.txt (dir interno), que
     * escribe el daemon espacio-stats con run-as. Formato:
     * "cpu=NN gpu=NN gclk=NN ts=EPOCH". fresh=1 si ts es reciente; si no hay
     * archivo o está viejo, fresh=0.
     */
    private int[] cpuGpu(Context ctx) {
        int cpu = 0, gpu = 0, fresh = 0;
        try {
            File dir = ctx.getFilesDir();
            if (dir != null) {
                File f = new File(dir, "stats.txt");
                if (f.exists()) {
                    String line;
                    try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                        line = br.readLine();
                    }
                    if (line != null) {
                        long ts = 0;
                        for (String tok : line.trim().split("\\s+")) {
                            int eq = tok.indexOf('=');
                            if (eq < 0) continue;
                            String k = tok.substring(0, eq), v = tok.substring(eq + 1);
                            try {
                                if ("cpu".equals(k)) cpu = clamp(Integer.parseInt(v));
                                else if ("gpu".equals(k)) gpu = clamp(Integer.parseInt(v));
                                else if ("ts".equals(k)) ts = Long.parseLong(v);
                            } catch (NumberFormatException ignored) {
                            }
                        }
                        long age = System.currentTimeMillis() / 1000L - ts;
                        if (ts > 0 && age >= 0 && age <= STALE_S) fresh = 1;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return new int[]{cpu, gpu, fresh};
    }

    private int clamp(int v) {
        return v < 0 ? 0 : (v > 100 ? 100 : v);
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

    private Bitmap draw(long[] st, long[] ra, long[] sw, int[] cg) {
        final int W = 860, H = 430;
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        // Fondo transparente: no se dibuja ninguna tarjeta.

        // --- Columna izquierda: título + 3 barras ---
        final float barLeft = 40, barRight = 548;
        c.drawText("// ESPACIO", barLeft, 56, neon(26, MAGENTA, true));

        float y = 108;
        y = bar(c, "ALMACENAMIENTO", st[0], st[1], y, barLeft, barRight);
        y = bar(c, "RAM", ra[0], ra[1], y, barLeft, barRight);
        if (sw[1] > 0) {
            bar(c, "SWAP / ZRAM", sw[0], sw[1], y, barLeft, barRight);
        } else {
            c.drawText("SWAP / ZRAM: N/A", barLeft, y + 10, neon(26, VIOLET, false));
        }

        // --- Columna derecha: dos orbes esféricos (CPU y GPU) ---
        boolean fresh = cg[2] == 1;
        float ox = 710, r = 84;
        orb(c, ox, 140, r, "CPU", cg[0], fresh, MAGENTA);
        orb(c, ox, 316, r, "GPU", cg[1], fresh, VIOLET);

        return bmp;
    }

    /** Dibuja una barra y devuelve la Y donde sigue la próxima. */
    private float bar(Canvas c, String label, long used, long total, float y, float left, float right) {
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

    /**
     * Orbe esférico cyberpunk en la paleta neón (misma que las barras): esfera
     * que BRILLA en su color (cyan/magenta/rojo según el %), con halo exterior,
     * degradé radial en-tono (no cromado gris), anillo de progreso neón con glow,
     * un reflejo especular chico y el % al centro. pct 0..100; si !fresh, se
     * dibuja atenuado y muestra "--".
     */
    private void orb(Canvas c, float cx, float cy, float r, String label, int pct, boolean fresh, int baseColor) {
        int col = fresh ? baseColor : DIM;
        RectF box = new RectF(cx - r, cy - r, cx + r, cy + r);

        // 1) Halo exterior: hace que la esfera "emita" luz neón
        if (fresh) {
            Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
            halo.setColor(col);
            halo.setShadowLayer(26f, 0, 0, col);
            c.drawCircle(cx, cy, r - 15, halo);
        }

        // 2) Anillo de fondo (track) tenue en el mismo tono
        Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(12f);
        track.setColor(Color.argb(60, Color.red(col), Color.green(col), Color.blue(col)));
        c.drawArc(box, 0, 360, false, track);

        // 3) Cuerpo esférico: degradé radial EN-TONO (reflejo claro → color → tono
        //    profundo del mismo color). Sin blanco dominante: la esfera queda neón.
        Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
        body.setShader(new RadialGradient(
                cx - r * 0.28f, cy - r * 0.33f, r * 1.25f,
                new int[]{lighten(col), col, deepen(col)},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r - 15, body);

        // 4) Arco de progreso neón con glow (desde arriba, horario)
        Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(13f);
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setColor(col);
        if (fresh) arc.setShadowLayer(16f, 0, 0, col);
        c.drawArc(box, -90, 360f * pct / 100f, false, arc);

        // 5) Reflejo especular chico arriba-izquierda (sutil, no lava el color)
        Paint gloss = new Paint(Paint.ANTI_ALIAS_FLAG);
        gloss.setShader(new RadialGradient(
                cx - r * 0.34f, cy - r * 0.40f, r * 0.55f,
                new int[]{Color.argb(fresh ? 95 : 45, 255, 255, 255), Color.argb(0, 255, 255, 255)},
                null,
                Shader.TileMode.CLAMP));
        c.drawCircle(cx - r * 0.20f, cy - r * 0.22f, r * 0.5f, gloss);

        // 6) Etiqueta (CPU/GPU) chica, centrada DENTRO del orbe, arriba del número
        Paint lab = neon(26, Color.WHITE, true);
        lab.setTextAlign(Paint.Align.CENTER);
        lab.setShadowLayer(10f, 0, 0, col);
        c.drawText(label, cx, cy - 16, lab);

        // 7) % grande, centrado DENTRO del orbe, debajo de la etiqueta
        Paint num = neon(44, Color.WHITE, true);
        num.setTextAlign(Paint.Align.CENTER);
        num.setShadowLayer(12f, 0, 0, col);
        c.drawText(fresh ? pct + "%" : "--", cx, cy + 30, num);
    }

    /** Aclara un color hacia su reflejo (tono claro del mismo color). */
    private int lighten(int col) {
        return Color.rgb(
                Math.min(255, Color.red(col) + 110),
                Math.min(255, Color.green(col) + 110),
                Math.min(255, Color.blue(col) + 110));
    }

    /** Tono profundo del mismo color (para el borde de la esfera, sin volverse gris). */
    private int deepen(int col) {
        return Color.rgb(
                Color.red(col) * 42 / 100,
                Color.green(col) * 42 / 100,
                Color.blue(col) * 42 / 100);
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
