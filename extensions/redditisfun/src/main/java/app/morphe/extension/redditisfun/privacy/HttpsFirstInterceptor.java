/*
 * Copyright 2026 nullfieldloop.
 *
 * Licensed under the GNU General Public License v3.0 (see LICENSE and NOTICE).
 */

package app.morphe.extension.redditisfun.privacy;

import java.io.IOException;

import app.morphe.extension.shared.settings.PatchSettings;
import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Upgrades http:// requests and WebView URLs to https:// (HTTPS-first) while Security hardening is enabled.
 */
public final class HttpsFirstInterceptor implements Interceptor {
    public static final String PREF_KEY = "morphe_patch_security_hardening";

    public static boolean isEnabled() {
        return PatchSettings.isEnabled(PREF_KEY, true);
    }

    public static String upgradeUrl(String url) {
        if (url == null || !isEnabled()) return url;
        if (url.regionMatches(true, 0, "http://", 0, 7)) {
            String rest = url.substring(7);
            String lower = rest.toLowerCase();
            if (lower.startsWith("localhost") || lower.startsWith("127.0.0.1")) {
                return url;
            }
            return "https://" + rest;
        }
        return url;
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        if (!isEnabled()) {
            return chain.proceed(request);
        }
        HttpUrl url = request.url();
        if ("http".equalsIgnoreCase(url.scheme())) {
            String host = url.host();
            if (!"localhost".equalsIgnoreCase(host) && !"127.0.0.1".equals(host)) {
                HttpUrl upgraded = url.newBuilder().scheme("https").build();
                request = request.newBuilder().url(upgraded).build();
            }
        }
        return chain.proceed(request);
    }
}
