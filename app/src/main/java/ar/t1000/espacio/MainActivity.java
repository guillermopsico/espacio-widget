package ar.t1000.espacio;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Pantalla simple: instrucciones + botón para forzar un refresco de los widgets. */
public class MainActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setGravity(Gravity.CENTER);
        ll.setBackgroundColor(Color.parseColor("#1C1C1E"));
        ll.setPadding(70, 70, 70, 70);

        TextView title = new TextView(this);
        title.setTextColor(Color.WHITE);
        title.setTextSize(28);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        title.setText("Espacio");
        ll.addView(title);

        TextView t = new TextView(this);
        t.setTextColor(Color.parseColor("#AEAEB2"));
        t.setTextSize(17);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 40, 0, 50);
        t.setText("Agregá el widget desde la pantalla de inicio:\n"
                + "mantené presionado → Widgets → Espacio.\n\n"
                + "Tocá el widget para actualizarlo.");
        ll.addView(t);

        Button refresh = new Button(this);
        refresh.setText("Actualizar widgets ahora");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, StorageWidget.class);
                i.setAction(StorageWidget.ACTION_REFRESH);
                sendBroadcast(i);

                // también fuerza un APPWIDGET_UPDATE por si acaso
                AppWidgetManager mgr = AppWidgetManager.getInstance(MainActivity.this);
                int[] ids = mgr.getAppWidgetIds(new ComponentName(MainActivity.this, StorageWidget.class));
                Intent u = new Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
                u.setComponent(new ComponentName(MainActivity.this, StorageWidget.class));
                u.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids);
                sendBroadcast(u);
            }
        });
        ll.addView(refresh);

        setContentView(ll);
    }
}
