package com.example.telemetriabarcorc;

import android.annotation.SuppressLint;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pantalla principal de la app Telemetria Barco RC.
 * Muestra la interfaz web del ESP32 (192.168.4.1) en un WebView a pantalla completa,
 * y comprueba periódicamente si el enlace sigue vivo, mostrando un aviso de
 * reconexión en caso contrario.
 */
public class MainActivity extends AppCompatActivity {

    // URL del panel de telemetría servido por el ESP32
    private static final String URL_TELEMETRIA = "http://192.168.4.1";

    // Intervalo de comprobación del enlace, en milisegundos
    private static final long INTERVALO_COMPROBACION_MS = 1000L;

    // Tiempo máximo de espera de la conexión de comprobación
    private static final int TIMEOUT_COMPROBACION_MS = 800;

    private WebView webViewTelemetria;
    private LinearLayout layoutEnlacePerdido;

    private final Handler handlerPrincipal = new Handler(Looper.getMainLooper());
    private final ExecutorService executorRed = Executors.newSingleThreadExecutor();

    // Indica si actualmente se está mostrando el aviso de enlace perdido,
    // para no recargar el WebView de forma repetida
    private boolean mostrandoEnlacePerdido = false;

    private final Runnable tareaComprobacionEnlace = new Runnable() {
        @Override
        public void run() {
            comprobarEnlaceEnSegundoPlano();
            handlerPrincipal.postDelayed(this, INTERVALO_COMPROBACION_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webViewTelemetria = findViewById(R.id.webViewTelemetria);
        layoutEnlacePerdido = findViewById(R.id.layoutEnlacePerdido);

        activarPantallaCompleta();
        mantenerPantallaEncendida();
        establecerBrilloMaximo();
        configurarWebView();

        webViewTelemetria.loadUrl(URL_TELEMETRIA);
    }

    @Override
    protected void onResume() {
        super.onResume();
        activarPantallaCompleta();
        handlerPrincipal.post(tareaComprobacionEnlace);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handlerPrincipal.removeCallbacks(tareaComprobacionEnlace);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executorRed.shutdownNow();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            activarPantallaCompleta();
        }
    }

    /**
     * Activa el modo inmersivo, ocultando las barras de sistema (navegación y estado),
     * de forma reutilizable para cualquier Activity de una app tipo "juego" a pantalla completa.
     */
    private void activarPantallaCompleta() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            View decorView = getWindow().getDecorView();
            decorView.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    /**
     * Evita que la pantalla se apague mientras la Activity esté visible.
     * Reutilizable en cualquier Activity que necesite mantenerse siempre encendida.
     */
    private void mantenerPantallaEncendida() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /**
     * Fuerza el brillo de la pantalla al máximo únicamente para esta Activity,
     * sin modificar el ajuste de brillo global del sistema.
     */
    private void establecerBrilloMaximo() {
        WindowManager.LayoutParams parametrosVentana = getWindow().getAttributes();
        parametrosVentana.screenBrightness = 1.0f;
        getWindow().setAttributes(parametrosVentana);
    }

    /**
     * Configura el WebView para cargar la interfaz de telemetría del ESP32:
     * habilita JavaScript y ajusta el WebViewClient para que las cargas se
     * gestionen dentro de la propia app.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private void configurarWebView() {
        webViewTelemetria.getSettings().setJavaScriptEnabled(true);
        webViewTelemetria.getSettings().setDomStorageEnabled(true);
        webViewTelemetria.setWebViewClient(new WebViewClient());
    }

    /**
     * Lanza en un hilo secundario una comprobación HTTP simple contra la URL
     * de telemetría para determinar si el ESP32 sigue respondiendo.
     */
    private void comprobarEnlaceEnSegundoPlano() {
        executorRed.execute(() -> {
            boolean enlaceActivo = comprobarSiElServidorResponde(URL_TELEMETRIA, TIMEOUT_COMPROBACION_MS);
            handlerPrincipal.post(() -> actualizarEstadoEnlace(enlaceActivo));
        });
    }

    /**
     * Comprueba de forma síncrona si una URL responde, mediante una petición HEAD.
     * Método reutilizable en otros proyectos para monitorizar la disponibilidad
     * de cualquier servidor HTTP local.
     *
     * @param urlTexto     URL a comprobar
     * @param timeoutMs    tiempo máximo de espera en milisegundos
     * @return true si el servidor responde correctamente, false en caso contrario
     */
    private boolean comprobarSiElServidorResponde(String urlTexto, int timeoutMs) {
        HttpURLConnection conexion = null;
        try {
            URL url = new URL(urlTexto);
            conexion = (HttpURLConnection) url.openConnection();
            conexion.setRequestMethod("HEAD");
            conexion.setConnectTimeout(timeoutMs);
            conexion.setReadTimeout(timeoutMs);
            int codigoRespuesta = conexion.getResponseCode();
            return codigoRespuesta >= 200 && codigoRespuesta < 400;
        } catch (IOException e) {
            return false;
        } finally {
            if (conexion != null) {
                conexion.disconnect();
            }
        }
    }

    /**
     * Actualiza la interfaz según el estado del enlace: muestra el aviso de
     * reconexión si se ha perdido, o vuelve a mostrar el WebView (recargándolo)
     * en cuanto el enlace se recupera.
     *
     * @param enlaceActivo true si el ESP32 respondió correctamente
     */
    private void actualizarEstadoEnlace(boolean enlaceActivo) {
        if (!enlaceActivo && !mostrandoEnlacePerdido) {
            mostrandoEnlacePerdido = true;
            layoutEnlacePerdido.setVisibility(View.VISIBLE);
            webViewTelemetria.setVisibility(View.INVISIBLE);
        } else if (enlaceActivo && mostrandoEnlacePerdido) {
            mostrandoEnlacePerdido = false;
            layoutEnlacePerdido.setVisibility(View.GONE);
            webViewTelemetria.setVisibility(View.VISIBLE);
            webViewTelemetria.loadUrl(URL_TELEMETRIA);
        }
    }
}
