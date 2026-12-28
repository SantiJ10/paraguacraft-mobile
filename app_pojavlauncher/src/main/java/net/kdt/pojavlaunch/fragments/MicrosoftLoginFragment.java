package net.kdt.pojavlaunch.fragments;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.authenticator.microsoft.MicrosoftBackgroundLogin;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;

public class MicrosoftLoginFragment extends Fragment {
    public static final String TAG = "MICROSOFT_LOGIN_FRAGMENT";
    private WebView mWebview;
    // Technically the client is blank (or there is none) when the fragment is initialized
    private boolean mBlankClient = true;

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        mWebview = (WebView) inflater.inflate(R.layout.fragment_microsoft_login, container, false);
        setWebViewSettings();
        if(savedInstanceState == null) startNewSession();
        else restoreWebViewState(savedInstanceState);
        return mWebview;
    }

    // WebView.restoreState() does not restore the WebSettings or the client, so set them there
    // separately. Note that general state should not be altered here (aka no loading pages, no manipulating back/front lists),
    // to avoid "undesirable side-effects"
    @SuppressLint("SetJavaScriptEnabled")
    private void setWebViewSettings() {
        WebSettings settings = mWebview.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        mWebview.setWebViewClient(new WebViewTrackClient());
        mBlankClient = false;
    }

    private void clearWebSession() {
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
            WebStorage.getInstance().deleteAllData();
            if (mWebview != null) {
                mWebview.clearCache(true);
                mWebview.clearFormData();
                mWebview.clearHistory();
            }
        } catch (Throwable ignored) {}
    }

    private void startNewSession() {
        CookieManager.getInstance().removeAllCookies((b)->{
            if (mWebview == null) return;
            WebStorage.getInstance().deleteAllData();
            mWebview.clearCache(true);
            mWebview.clearFormData();
            mWebview.clearHistory();
            mWebview.loadUrl("https://login.live.com/oauth20_authorize.srf" +
                    "?client_id=" + MicrosoftBackgroundLogin.CLIENT_ID +
                    "&response_type=code" +
                    "&scope=XboxLive.signin%20offline_access" +
                    "&redirect_uri=https%3A%2F%2Flogin.live.com%2Foauth20_desktop.srf" +
                    "&prompt=select_account");
        });
    }

    private void restoreWebViewState(Bundle savedInstanceState) {
        Log.i("MSAuthFragment","Restoring state...");
        if(mWebview.restoreState(savedInstanceState) == null) {
            Log.w("MSAuthFragment", "Failed to restore state, starting afresh");
            // if, for some reason, we failed to restore our session,
            // just start afresh
            startNewSession();
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        // If we have switched to a blank client and haven't fully gone though the lifecycle callbacks to restore it,
        // restore it here.
        if(mBlankClient) mWebview.setWebViewClient(new WebViewTrackClient());
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        // Since the value cannot be null, just create a "blank" client. This is done to not let Android
        // kill us if something happens after the state gets saved, when we can't do fragment transitions
        mWebview.setWebViewClient(new WebViewClient());
        // For some dumb reason state is saved even when Android won't actually destroy the activity.
        // Let the fragment know that the client is blank so that we can restore it in onStart()
        // (it was the earliest lifecycle call actually invoked in this case)
        mBlankClient = true;
        super.onSaveInstanceState(outState);
        mWebview.saveState(outState);
    }

    @Override
    public void onDestroyView() {
        clearWebSession();
        if (mWebview != null) {
            mWebview.destroy();
            mWebview = null;
        }
        super.onDestroyView();
    }

    /* Expose webview actions to others */
    public boolean canGoBack(){ return mWebview != null && mWebview.canGoBack();}
    public void goBack(){ if (mWebview != null) mWebview.goBack();}

    /** Client to track when to sent the data to the launcher */
    class WebViewTrackClient extends WebViewClient {

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            boolean isV2Redirect = url.startsWith(MicrosoftBackgroundLogin.DESKTOP_REDIRECT)
                    && (url.contains("code=") || url.contains("error="));
            boolean isLegacyRedirect = url.startsWith("ms-xal-00000000402b5328");
            if (isV2Redirect || isLegacyRedirect) {
                Uri parsed = Uri.parse(url);
                clearWebSession();
                String code = parsed.getQueryParameter("code");
                if (code == null || code.isEmpty()) {
                    Toast.makeText(view.getContext(), R.string.global_error, Toast.LENGTH_SHORT).show();
                    Tools.backToMainMenu(requireActivity());
                    return true;
                }
                Uri tagged = parsed.buildUpon()
                        .appendQueryParameter("pg_client_id",
                                isLegacyRedirect ? MicrosoftBackgroundLogin.LEGACY_CLIENT_ID : MicrosoftBackgroundLogin.CLIENT_ID)
                        .build();
                ExtraCore.setValue(ExtraConstants.MICROSOFT_LOGIN_TODO, tagged);
                Toast.makeText(view.getContext(), "Iniciando sesión con Microsoft…", Toast.LENGTH_SHORT).show();
                Tools.backToMainMenu(requireActivity());

                return true;
            }

            // Sometimes, the user just clicked cancel
            if(url.contains("res=cancel")){
                clearWebSession();
                requireActivity().onBackPressed();
                return true;
            }


            return super.shouldOverrideUrlLoading(view, url);
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {}

        @Override
        public void onPageFinished(WebView view, String url) {}
    }


}
