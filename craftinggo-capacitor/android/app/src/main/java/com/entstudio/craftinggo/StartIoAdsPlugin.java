package com.entstudio.craftinggo;

import android.util.Log;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.startapp.sdk.adsbase.Ad;
import com.startapp.sdk.adsbase.StartAppAd;
import com.startapp.sdk.adsbase.StartAppSDK;
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener;
import com.startapp.sdk.adsbase.adlisteners.AdEventListener;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Start.io reklam köprüsü (Capacitor eklentisi).
 *
 * JS tarafı: Capacitor.Plugins.StartIoAds.showRewarded() / showInterstitial()
 * Her ikisi de { rewarded: boolean, id: string, reason: string } döndürür.
 * rewarded yalnızca Start.io "video tamamlandı" bildirimi geldiyse true olur.
 *
 * Start.io SDK 5.3.1 imzaları AAR icinden dogrulandi:
 *   StartAppSDK.initParams(Context, String).setReturnAdsEnabled(boolean).setCallback(Runnable).init()
 *   StartAppSDK.setTestAdsEnabled(boolean)
 *   StartAppAd.disableSplash() (statik)
 *   StartAppAd.loadAd(AdMode, AdEventListener), showAd(AdDisplayListener) -> boolean
 *   StartAppAd.setVideoListener(adlisteners.VideoListener) / onVideoCompleted()
 */
@CapacitorPlugin(name = "StartIoAds")
public class StartIoAdsPlugin extends Plugin {

    private static final String APP_ID = "205489527";

    // GERCEK REKLAMLAR ACIK. Test reklamlarina donmek icin true yapin (kendi gercek reklaminize tiklamayin!).
    private static final boolean TEST_ADS = true;

    private static final long LOAD_TIMEOUT_MS = 15000;   // reklam yuklenemezse vazgec
    private static final long WATCHDOG_MS = 180000;      // takilan oturumu serbest birak

    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean busy = false;                 // yalnizca ana thread'den okunur/yazilir
    private volatile boolean sdkReady = false;    // SDK init callback'i geldiginde true olur
    private Session interstitialSession;          // yalnizca ana thread'den okunur/yazilir

    @Override
    public void load() {
        StartAppSDK.setTestAdsEnabled(TEST_ADS);
        StartAppSDK.initParams(getActivity(), APP_ID)
                .setReturnAdsEnabled(false)
                .setCallback(new Runnable() {
                    @Override
                    public void run() {
                        sdkReady = true;
                        Log.i("StartIoAds", "SDK_INIT_SUCCESS");
                    }
                })
                .init();
        disableSplashAds();
    }

    /** Splash reklamlari kapali. SDK 5.3.1'de statik StartAppAd.disableSplash() dogrulandi. */
    private void disableSplashAds() {
        StartAppAd.disableSplash();
    }

    @PluginMethod
    public void showRewarded(final PluginCall call) {
        if (getActivity() == null) {
            resolveNo(call, "no_activity");
            return;
        }
        getActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                startRewarded(call);
            }
        });
    }

    @PluginMethod
    public void showInterstitial(final PluginCall call) {
        if (getActivity() == null) {
            resolveNo(call, "no_activity");
            return;
        }
        getActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                startInterstitial(call);
            }
        });
    }

    /**
     * Gosterilmemis bir geçiş reklami istegini iptal eder. Reklam daha once gosterilmeye baslandiysa iptal edilmez
     * ve { cancelled: false } doner; JS tarafi kapanmasini bekler.
     */
    @PluginMethod
    public void cancelInterstitial(final PluginCall call) {
        if (getActivity() == null) {
            JSObject r = new JSObject();
            r.put("cancelled", false);
            call.resolve(r);
            return;
        }
        getActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                JSObject r = new JSObject();
                Session s = interstitialSession;
                if (s != null && !s.shown && !s.finished.get()) {
                    s.finish(false, "cancelled"); // bekleyen showInterstitial cagrisini de sonuclandirir
                    r.put("cancelled", true);
                } else {
                    r.put("cancelled", false);
                }
                call.resolve(r);
            }
        });
    }

    // ---------------------------------------------------------------- Rewarded

    private void startRewarded(PluginCall call) {
        if (!sdkReady) {
            resolveNo(call, "not_ready");
            return;
        }
        if (busy) {
            resolveNo(call, "busy");
            return;
        }
        final Session s = new Session(call);
        final StartAppAd ad = new StartAppAd(getActivity());

        ad.loadAd(StartAppAd.AdMode.REWARDED_VIDEO, new AdEventListener() {
            @Override
            public void onReceiveAd(@NonNull Ad received) {
                if (s.finished.get()) return; // zaman asimindan sonra gelen reklami gosterme
                Log.i("StartIoAds", "AD_LOAD_SUCCESS type=rewarded");
                s.loaded();

                // Odul yalnizca bu bildirimle verilir.
                ad.setVideoListener(() -> {
                    Log.i("StartIoAds", "REWARDED_VIDEO_COMPLETED");
                    s.finish(true, "completed");
                });

                boolean wasShown = ad.showAd(new AdDisplayListener() {
                    @Override
                    public void adHidden(Ad shown) {
                        s.finish(false, "closed");
                    }

                    @Override
                    public void adDisplayed(Ad shown) { }

                    @Override
                    public void adClicked(Ad shown) { }

                    @Override
                    public void adNotDisplayed(Ad shown) {
                        Log.w("StartIoAds", "REWARDED_AD_NOT_DISPLAYED");
                        s.finish(false, "not_displayed");
                    }
                });
                if (!wasShown) {
                    Log.w("StartIoAds", "REWARDED_AD_NOT_DISPLAYED");
                    s.finish(false, "not_displayed");
                }
            }

            @Override
            public void onFailedToReceiveAd(@Nullable Ad failed) {
                String detail = logLoadFailure("rewarded", failed);
                s.finish(false, "load_failed: " + detail);
            }
        });
    }

    // ------------------------------------------------------------ Interstitial

    private void startInterstitial(PluginCall call) {
        if (!sdkReady) {
            resolveNo(call, "not_ready");
            return;
        }
        if (busy) {
            resolveNo(call, "busy");
            return;
        }
        final Session s = new Session(call);
        interstitialSession = s;
        final StartAppAd ad = new StartAppAd(getActivity());

        ad.loadAd(new AdEventListener() {
            @Override
            public void onReceiveAd(@NonNull Ad received) {
                if (s.finished.get()) return; // iptal edilmis veya zaman asimina ugramis: gec gelen reklam gosterilmez
                Log.i("StartIoAds", "AD_LOAD_SUCCESS type=interstitial");
                s.loaded();
                s.shown = true;
                boolean wasShown = ad.showAd(new AdDisplayListener() {
                    @Override
                    public void adHidden(Ad shown) {
                        s.finish(false, "closed");
                    }

                    @Override
                    public void adDisplayed(Ad shown) { }

                    @Override
                    public void adClicked(Ad shown) { }

                    @Override
                    public void adNotDisplayed(Ad shown) {
                        Log.w("StartIoAds", "INTERSTITIAL_AD_NOT_DISPLAYED");
                        s.finish(false, "not_displayed");
                    }
                });
                if (!wasShown) {
                    Log.w("StartIoAds", "INTERSTITIAL_AD_NOT_DISPLAYED");
                    s.finish(false, "not_displayed");
                }
            }

            @Override
            public void onFailedToReceiveAd(@Nullable Ad failed) {
                String detail = logLoadFailure("interstitial", failed);
                s.finish(false, "load_failed: " + detail);
            }
        });
    }

    // ----------------------------------------------------------------- Yardimci

    private void resolveNo(PluginCall call, String reason) {
        if ("not_ready".equals(reason)) {
            Log.w("StartIoAds", "AD_NOT_READY");
        }
        JSObject r = new JSObject();
        r.put("rewarded", false);
        r.put("id", "");
        r.put("reason", reason);
        call.resolve(r);
    }

    @NonNull
    private String logLoadFailure(@NonNull String type, @Nullable Ad failed) {
        String detail = failed == null || failed.getErrorMessage() == null
                ? "No ad error details"
                : failed.getErrorMessage();
        String normalized = detail.toLowerCase(Locale.US);
        if (normalized.contains("no_fill")
                || normalized.contains("no fill")
                || normalized.contains("no-fill")
                || normalized.contains("no ad available")
                || normalized.contains("no ads available")) {
            Log.w("StartIoAds", "AD_NO_FILL type=" + type + " detail=" + detail);
        } else {
            Log.e("StartIoAds", "AD_LOAD_FAILED type=" + type + " detail=" + detail);
        }
        return detail;
    }

    /** Tek bir reklam gosteriminin durumu. finish() en fazla bir kez calisir (cift odul korumasi). */
    private class Session {
        final PluginCall call;
        final String id = UUID.randomUUID().toString();
        final AtomicBoolean finished = new AtomicBoolean(false);
        volatile boolean shown = false;

        final Runnable loadTimeout = new Runnable() {
            @Override
            public void run() {
                Log.e("StartIoAds", "AD_LOAD_FAILED detail=load timeout");
                finish(false, "timeout");
            }
        };
        final Runnable watchdog = new Runnable() {
            @Override
            public void run() {
                finish(false, "watchdog");
            }
        };

        Session(PluginCall call) {
            this.call = call;
            busy = true;
            main.postDelayed(loadTimeout, LOAD_TIMEOUT_MS);
            main.postDelayed(watchdog, WATCHDOG_MS);
        }

        void loaded() {
            main.removeCallbacks(loadTimeout);
        }

        void finish(boolean rewarded, String reason) {
            if (!finished.compareAndSet(false, true)) return;
            main.removeCallbacks(loadTimeout);
            main.removeCallbacks(watchdog);
            busy = false;
            if (interstitialSession == this) interstitialSession = null;
            JSObject r = new JSObject();
            r.put("rewarded", rewarded);
            r.put("id", id);
            r.put("reason", reason);
            call.resolve(r);
        }
    }
}
