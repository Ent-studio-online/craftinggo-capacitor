package com.entstudio.craftinggo;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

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

@CapacitorPlugin(name = "StartAds")
public class StartAdsPlugin extends Plugin {

    private static final String TAG = "StartAds";
    private static final String APP_ID = "205489527";
    private static final boolean TEST_ADS = true;
    private static final long LOAD_TIMEOUT_MS = 20000;
    private static final long SHOW_TIMEOUT_MS = 120000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean sdkReady;
    private boolean adInProgress;

    @Override
    public void load() {
        Activity activity = getActivity();
        if (activity == null) {
            Log.e(TAG, "SDK_INIT_FAILED reason=no_activity");
            return;
        }

        try {
            StartAppSDK.setTestAdsEnabled(TEST_ADS);
            StartAppAd.disableSplash();
            StartAppSDK.initParams(activity, APP_ID)
                    .setCallback(() -> {
                        sdkReady = true;
                        Log.i(TAG, "SDK_INIT_SUCCESS testAds=" + TEST_ADS);
                    })
                    .init();
        } catch (RuntimeException error) {
            Log.e(TAG, "SDK_INIT_FAILED", error);
            showStatus(activity, "load_failed");
        }
    }

    @PluginMethod
    public void showRewarded(PluginCall call) {
        show(call, true);
    }

    @PluginMethod
    public void showInterstitial(PluginCall call) {
        show(call, false);
    }

    private void show(PluginCall call, boolean rewarded) {
        Activity activity = getActivity();
        if (activity == null) {
            Log.w(TAG, "AD_NOT_READY type=" + adType(rewarded) + " result=not_ready");
            resolve(call, "not_ready", false, "");
            return;
        }

        activity.runOnUiThread(() -> {
            if (!sdkReady) {
                Log.w(TAG, "AD_NOT_READY type=" + adType(rewarded) + " result=not_ready");
                showStatus(activity, "not_ready");
                resolve(call, "not_ready", false, "");
                return;
            }
            loadAndShow(activity, call, rewarded);
        });
    }

    private void loadAndShow(Activity activity, PluginCall call, boolean rewarded) {
        if (!sdkReady || activity.isFinishing() || activity.isDestroyed()) {
            Log.w(TAG, "AD_NOT_READY type=" + adType(rewarded) + " result=not_ready");
            showStatus(activity, "not_ready");
            resolve(call, "not_ready", false, "");
            return;
        }
        if (adInProgress) {
            Log.w(TAG, "AD_NOT_READY type=" + adType(rewarded) + " result=not_ready reason=busy");
            showStatus(activity, "not_ready");
            resolve(call, "not_ready", false, "");
            return;
        }

        adInProgress = true;
        Session session = new Session(activity, call, rewarded);
        final StartAppAd ad;
        try {
            ad = new StartAppAd(activity);
        } catch (RuntimeException error) {
            Log.e(TAG, "AD_LOAD_FAILED type=" + adType(rewarded) + " result=load_failed", error);
            showStatus(activity, "load_failed");
            session.finish("load_failed", false);
            return;
        }

        AdEventListener loadListener = new AdEventListener() {
            @Override
            public void onReceiveAd(@NonNull Ad received) {
                if (session.finished.get()) return;

                session.loaded();
                Log.i(TAG, "AD_LOAD_SUCCESS type=" + adType(rewarded) + " result=success");
                showStatus(activity, "load_success");
                try {
                    if (rewarded) {
                        ad.setVideoListener(() -> {
                            Log.i(TAG, "AD_SHOW_SUCCESS type=rewarded result=completed");
                            showStatus(activity, "completed");
                            session.finish("completed", true);
                        });
                    }

                    boolean shown = ad.showAd(new AdDisplayListener() {
                    @Override
                    public void adDisplayed(Ad displayed) {
                        Log.i(TAG, "AD_SHOW_SUCCESS type=" + adType(rewarded) + " result=displayed");
                        showStatus(activity, "show_success");
                        session.displayed();
                    }

                    @Override
                    public void adHidden(Ad hidden) {
                        Log.i(TAG, "AD_SHOW_SUCCESS type=" + adType(rewarded) + " result=closed");
                        showStatus(activity, "closed");
                        session.finish("closed", false);
                    }

                    @Override
                    public void adClicked(Ad clicked) {
                        Log.i(TAG, "AD_CLICKED type=" + adType(rewarded));
                    }

                    @Override
                    public void adNotDisplayed(Ad notDisplayed) {
                        Log.e(TAG, "AD_SHOW_FAILED type=" + adType(rewarded) + " result=not_displayed");
                        showStatus(activity, "not_displayed");
                        session.finish("not_displayed", false);
                    }
                    });

                    if (!shown) {
                        Log.e(TAG, "AD_SHOW_FAILED type=" + adType(rewarded) + " result=not_displayed");
                        showStatus(activity, "not_displayed");
                        session.finish("not_displayed", false);
                    }
                } catch (RuntimeException error) {
                    Log.e(TAG, "AD_SHOW_FAILED type=" + adType(rewarded), error);
                    showStatus(activity, "not_displayed");
                    session.finish("not_displayed", false);
                }
            }

            @Override
            public void onFailedToReceiveAd(@Nullable Ad failed) {
                String detail = failed == null || failed.getErrorMessage() == null
                        ? "No ad error details"
                        : failed.getErrorMessage();
                String normalized = detail.toLowerCase(Locale.US);
                if (normalized.contains("no_fill")
                        || normalized.contains("no fill")
                        || normalized.contains("no-fill")
                        || normalized.contains("no ad available")
                        || normalized.contains("no ads available")) {
                    Log.w(TAG, "AD_NO_FILL type=" + adType(rewarded) + " result=no_fill detail=" + detail);
                    showStatus(activity, "no_fill");
                    session.finish("no_fill", false);
                } else {
                    Log.e(TAG, "AD_LOAD_FAILED type=" + adType(rewarded) + " result=load_failed detail=" + detail);
                    showStatus(activity, "load_failed");
                    session.finish("load_failed", false);
                }
            }
        };

        try {
            if (rewarded) {
                ad.loadAd(StartAppAd.AdMode.REWARDED_VIDEO, loadListener);
            } else {
                ad.loadAd(loadListener);
            }
        } catch (RuntimeException error) {
            Log.e(TAG, "AD_LOAD_FAILED type=" + adType(rewarded) + " result=load_failed", error);
            showStatus(activity, "load_failed");
            session.finish("load_failed", false);
        }
    }

    private void showStatus(Activity activity, String status) {
        String message;
        switch (status) {
            case "load_success":
                message = "Reklam yüklendi";
                break;
            case "show_success":
                message = "Reklam gösteriliyor";
                break;
            case "completed":
                message = "Reklam tamamlandı";
                break;
            case "closed":
                message = "Reklam kapandı";
                break;
            case "no_fill":
                message = "Şu an reklam yok";
                break;
            case "not_ready":
                message = "Reklam henüz hazır değil";
                break;
            case "not_displayed":
                message = "Reklam gösterilemedi";
                break;
            default:
                message = "Reklam yüklenemedi";
                break;
        }
        main.post(() -> Toast.makeText(activity, message, Toast.LENGTH_SHORT).show());
    }

    private void resolve(PluginCall call, String status, boolean rewarded, String id) {
        JSObject result = new JSObject();
        result.put("status", status);
        result.put("rewarded", rewarded);
        result.put("id", id);
        call.resolve(result);
    }

    @NonNull
    private String adType(boolean rewarded) {
        return rewarded ? "rewarded" : "interstitial";
    }

    private final class Session {
        final Activity activity;
        final PluginCall call;
        final String id = UUID.randomUUID().toString();
        final AtomicBoolean finished = new AtomicBoolean(false);
        final boolean rewarded;
        final Runnable timeout;
        final Runnable showTimeout;

        Session(Activity activity, PluginCall call, boolean rewarded) {
            this.activity = activity;
            this.call = call;
            this.rewarded = rewarded;
            timeout = () -> {
                Log.e(TAG, "AD_LOAD_FAILED type=" + adType(rewarded) + " result=load_failed reason=timeout");
                showStatus(activity, "load_failed");
                finish("load_failed", false);
            };
            showTimeout = () -> {
                Log.e(TAG, "AD_SHOW_FAILED type=" + adType(rewarded) + " result=timeout");
                showStatus(activity, "not_displayed");
                finish("not_displayed", false);
            };
            main.postDelayed(timeout, LOAD_TIMEOUT_MS);
        }

        void loaded() {
            main.removeCallbacks(timeout);
        }

        void displayed() {
            main.postDelayed(showTimeout, SHOW_TIMEOUT_MS);
        }

        void finish(String status, boolean rewarded) {
            if (!finished.compareAndSet(false, true)) return;
            main.post(() -> {
                main.removeCallbacks(timeout);
                main.removeCallbacks(showTimeout);
                adInProgress = false;
                resolve(call, status, rewarded, rewarded ? id : "");
            });
        }
    }
}
