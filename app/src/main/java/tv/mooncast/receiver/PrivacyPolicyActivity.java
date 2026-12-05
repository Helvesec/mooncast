package tv.mooncast.receiver;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Displays the published policy on TVs that have no browser. */
public final class PrivacyPolicyActivity extends Activity {
    private WebView page;

    @SuppressLint("SetJavaScriptEnabled") // The policy decodes its contact in JavaScript. No native bridge is exposed.
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Uri policy = Uri.parse(getString(R.string.privacy_policy_url));
        page = new WebView(this);
        page.getSettings().setAllowContentAccess(false);
        page.getSettings().setAllowFileAccess(false);
        page.getSettings().setJavaScriptEnabled(true);
        page.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view,
                    WebResourceRequest request) {
                // The policy can scroll to an anchor within its own page.
                return !policy.equals(request.getUrl().buildUpon().fragment(null).build());
            }
        });
        page.setFocusable(true);
        setContentView(page);
        page.requestFocus();
        page.loadUrl(policy.toString());
    }

    @Override protected void onDestroy() {
        ((ViewGroup) page.getParent()).removeView(page);
        page.destroy();
        super.onDestroy();
    }
}
