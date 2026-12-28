package net.kdt.pojavlaunch.authenticator.microsoft;

import static net.kdt.pojavlaunch.PojavApplication.sExecutorService;

import android.util.ArrayMap;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.PojavProfile;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.authenticator.listener.DoneListener;
import net.kdt.pojavlaunch.authenticator.listener.ErrorListener;
import net.kdt.pojavlaunch.authenticator.listener.ProgressListener;
import net.kdt.pojavlaunch.value.MinecraftAccount;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.ProtocolException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

/** Performs Microsoft OAuth (v2 Paraguacraft Azure + legacy Pojav compat + Device Code flow). */
public class MicrosoftBackgroundLogin {
    public static final String CLIENT_ID = "72fb7c48-c2f5-4d13-b0e7-9835b3b906c0";
    public static final String DEVICE_CLIENT_ID = "d772766b-19b4-4f69-b353-989f890c5d3b";
    public static final String LEGACY_CLIENT_ID = "00000000402b5328";
    public static final String DESKTOP_REDIRECT = "https://login.live.com/oauth20_desktop.srf";
    public static final String V2_SCOPE = "XboxLive.signin offline_access";
    public static final String VERIFY_URI = "https://www.microsoft.com/link";

    private static final String LEGACY_TOKEN_URL = "https://login.live.com/oauth20_token.srf";
    private static final String V2_TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
    private static final String V2_DEVICE_CODE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
    private static final String xblAuthUrl = "https://user.auth.xboxlive.com/user/authenticate";
    private static final String xstsAuthUrl = "https://xsts.auth.xboxlive.com/xsts/authorize";
    private static final String mcLoginUrl = "https://api.minecraftservices.com/authentication/login_with_xbox";
    private static final String mcProfileUrl = "https://api.minecraftservices.com/minecraft/profile";
    private static final String mcStoreUrl = "https://api.minecraftservices.com/entitlements/mcstore";

    private static final int HTTP_CONNECT_TIMEOUT_MS = 15000;
    private static final int HTTP_READ_TIMEOUT_MS = 20000;

    private final boolean mIsRefresh;
    private final String mAuthCode;
    private final String mClientId;
    @Nullable private final String mPreAcquiredAccessToken;
    @Nullable private final String mPreAcquiredRefreshToken;

    private static final Map<Long, Integer> XSTS_ERRORS;
    static {
        XSTS_ERRORS = new ArrayMap<>();
        XSTS_ERRORS.put(2148916233L, R.string.xerr_no_account);
        XSTS_ERRORS.put(2148916235L, R.string.xerr_not_available);
        XSTS_ERRORS.put(2148916236L, R.string.xerr_adult_verification);
        XSTS_ERRORS.put(2148916237L, R.string.xerr_adult_verification);
        XSTS_ERRORS.put(2148916238L, R.string.xerr_child);
    }

    public static final class DeviceCodeInfo {
        public final String deviceCode;
        public final String userCode;
        public final String verificationUri;
        public final int expiresInSec;
        public final int intervalSec;

        public DeviceCodeInfo(String deviceCode, String userCode, String verificationUri, int expiresInSec, int intervalSec) {
            this.deviceCode = deviceCode;
            this.userCode = userCode;
            this.verificationUri = verificationUri;
            this.expiresInSec = expiresInSec;
            this.intervalSec = intervalSec;
        }
    }

    public static final class DevicePollResult {
        public final boolean pending;
        public final boolean slowDown;
        public final boolean expired;
        public final boolean declined;
        @Nullable public final String accessToken;
        @Nullable public final String refreshToken;
        @Nullable public final String errorMessage;

        private DevicePollResult(boolean pending, boolean slowDown, boolean expired, boolean declined,
                                 @Nullable String accessToken, @Nullable String refreshToken, @Nullable String errorMessage) {
            this.pending = pending;
            this.slowDown = slowDown;
            this.expired = expired;
            this.declined = declined;
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.errorMessage = errorMessage;
        }

        public static DevicePollResult pending(boolean slowDown) {
            return new DevicePollResult(true, slowDown, false, false, null, null, null);
        }

        public static DevicePollResult success(String accessToken, String refreshToken) {
            return new DevicePollResult(false, false, false, false, accessToken, refreshToken, null);
        }

        public static DevicePollResult error(boolean expired, boolean declined, String msg) {
            return new DevicePollResult(false, false, expired, declined, null, null, msg);
        }
    }

    /* Fields used to fill the account */
    public String msRefreshToken;
    public String mcName;
    public String mcToken;
    public String mcUuid;
    public boolean doesOwnGame, hasProfile = false;
    public long expiresAt;

    public MicrosoftBackgroundLogin(boolean isRefresh, String authCode) {
        this(isRefresh, authCode, LEGACY_CLIENT_ID);
    }

    public MicrosoftBackgroundLogin(boolean isRefresh, String authCode, @Nullable String clientId) {
        mIsRefresh = isRefresh;
        mAuthCode = authCode;
        mClientId = (clientId == null || clientId.trim().isEmpty()) ? LEGACY_CLIENT_ID : clientId.trim();
        mPreAcquiredAccessToken = null;
        mPreAcquiredRefreshToken = null;
    }

    private MicrosoftBackgroundLogin(String preAccessToken, String preRefreshToken, String clientId) {
        mIsRefresh = false;
        mAuthCode = "";
        mClientId = clientId;
        mPreAcquiredAccessToken = preAccessToken;
        mPreAcquiredRefreshToken = preRefreshToken;
    }

    public static MicrosoftBackgroundLogin fromAccessToken(String msAccessToken, String msRefreshToken, String clientId) {
        return new MicrosoftBackgroundLogin(msAccessToken, msRefreshToken,
                (clientId == null || clientId.isEmpty()) ? DEVICE_CLIENT_ID : clientId);
    }

    private boolean isLegacyClient() {
        return LEGACY_CLIENT_ID.equals(mClientId);
    }

    /** Request a Microsoft Device Code for browser / QR sign-in. Must be called off UI thread. */
    public static DeviceCodeInfo requestDeviceCode() throws IOException, JSONException {
        String formData = convertToFormData(
                "client_id", DEVICE_CLIENT_ID,
                "scope", V2_SCOPE
        );
        HttpURLConnection conn = (HttpURLConnection) new URL(V2_DEVICE_CODE_URL).openConnection();
        try {
            byte[] payload = formData.getBytes(StandardCharsets.UTF_8);
            conn.setConnectTimeout(HTTP_CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(HTTP_READ_TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setRequestProperty("Content-Length", Integer.toString(payload.length));
            conn.setUseCaches(false);
            conn.setDoInput(true);
            conn.setDoOutput(true);
            conn.connect();
            try (OutputStream wr = conn.getOutputStream()) {
                wr.write(payload);
            }
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
                return new DeviceCodeInfo(
                        jo.getString("device_code"),
                        jo.getString("user_code"),
                        jo.optString("verification_uri", VERIFY_URI),
                        jo.optInt("expires_in", 900),
                        Math.max(3, jo.optInt("interval", 5))
                );
            }
            InputStream err = conn.getErrorStream();
            String msg = err != null ? Tools.read(err) : conn.getResponseMessage();
            throw new IOException("No se pudo iniciar Device Code (HTTP " + code + "): " + msg);
        } finally {
            conn.disconnect();
        }
    }

    /** Poll Microsoft token endpoint once for a Device Code. Must be called off UI thread. */
    public static DevicePollResult pollDeviceCode(String deviceCode) throws IOException, JSONException {
        String formData = convertToFormData(
                "grant_type", "urn:ietf:params:oauth:grant-type:device_code",
                "client_id", DEVICE_CLIENT_ID,
                "device_code", deviceCode
        );
        HttpURLConnection conn = (HttpURLConnection) new URL(V2_TOKEN_URL).openConnection();
        try {
            byte[] payload = formData.getBytes(StandardCharsets.UTF_8);
            conn.setConnectTimeout(HTTP_CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(HTTP_READ_TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setRequestProperty("Content-Length", Integer.toString(payload.length));
            conn.setUseCaches(false);
            conn.setDoInput(true);
            conn.setDoOutput(true);
            conn.connect();
            try (OutputStream wr = conn.getOutputStream()) {
                wr.write(payload);
            }
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
                return DevicePollResult.success(
                        jo.getString("access_token"),
                        jo.optString("refresh_token", "")
                );
            }
            InputStream err = conn.getErrorStream();
            String body = err != null ? Tools.read(err) : "";
            String errorCode = "";
            String desc = conn.getResponseMessage();
            if (!body.isEmpty()) {
                try {
                    JSONObject jo = new JSONObject(body);
                    errorCode = jo.optString("error", "");
                    desc = jo.optString("error_description", desc);
                } catch (JSONException ignored) {}
            }
            if ("authorization_pending".equals(errorCode)) {
                return DevicePollResult.pending(false);
            }
            if ("slow_down".equals(errorCode)) {
                return DevicePollResult.pending(true);
            }
            if ("expired_token".equals(errorCode)) {
                return DevicePollResult.error(true, false, "El código expiró. Generá uno nuevo.");
            }
            if ("authorization_declined".equals(errorCode) || "access_denied".equals(errorCode)) {
                return DevicePollResult.error(false, true, "Inicio de sesión cancelado.");
            }
            return DevicePollResult.error(false, false, desc != null ? desc : ("HTTP " + code));
        } finally {
            conn.disconnect();
        }
    }

    /** Performs a full login asynchronously, calling back listeners on UI thread. */
    public void performLogin(@Nullable final ProgressListener progressListener,
                             @Nullable final DoneListener doneListener,
                             @Nullable final ErrorListener errorListener) {
        sExecutorService.execute(() -> {
            try {
                MinecraftAccount acc = performLoginBlocking(progressListener);
                if (doneListener != null) {
                    Tools.runOnUiThread(() -> doneListener.onLoginDone(acc));
                }
            } catch (Exception e) {
                Log.e("MicroAuth", "Exception thrown during authentication", e);
                if (errorListener != null) {
                    Tools.runOnUiThread(() -> errorListener.onLoginError(e));
                }
            }
            ProgressLayout.clearProgress(ProgressLayout.AUTHENTICATE_MICROSOFT);
        });
    }

    /** Synchronous login/refresh pipeline (caller must run off the main thread). */
    public MinecraftAccount performLoginBlocking(@Nullable final ProgressListener progressListener) throws IOException, JSONException {
        notifyProgress(progressListener, 1);
        String accessToken;
        if (mPreAcquiredAccessToken != null && !mPreAcquiredAccessToken.isEmpty()) {
            accessToken = mPreAcquiredAccessToken;
            msRefreshToken = mPreAcquiredRefreshToken != null ? mPreAcquiredRefreshToken : "0";
        } else {
            accessToken = acquireAccessToken(mIsRefresh, mAuthCode);
        }
        notifyProgress(progressListener, 2);
        String xboxLiveToken = acquireXBLToken(accessToken);
        notifyProgress(progressListener, 3);
        String[] xsts = acquireXsts(xboxLiveToken);
        notifyProgress(progressListener, 4);
        String mcJwt = acquireMinecraftToken(xsts[0], xsts[1]);
        notifyProgress(progressListener, 5);
        checkMcProfile(mcJwt);
        fetchOwnedItems(mcJwt);

        if (!hasProfile && doesOwnGame) {
            throw new PresentedException(R.string.minecraft_no_username_set);
        } else if (!doesOwnGame) {
            mcName = "Demo.Player";
            mcUuid = "00000000-0000-0000-0000-000000000000";
        } else if (mcName == null || mcUuid == null) {
            throw new IllegalStateException("Profile verification returned incomplete data");
        }

        // Handle Mojang username renames cleanly so duplicate .json files are not left behind.
        removeRenamedAccountDuplicate(mcUuid, mcName);

        MinecraftAccount acc = MinecraftAccount.load(mcName);
        if (acc == null) acc = new MinecraftAccount();
        acc.xuid = xsts[0];
        acc.clientToken = "0";
        acc.accessToken = mcJwt;
        acc.username = mcName;
        acc.profileId = mcUuid;
        acc.isMicrosoft = true;
        acc.yggdrasilServer = null;
        acc.yggdrasilPrefetched = null;
        acc.msClientId = mClientId;
        acc.msaRefreshToken = (msRefreshToken != null && !msRefreshToken.isEmpty()) ? msRefreshToken : acc.msaRefreshToken;
        acc.expiresAt = expiresAt;
        acc.updateSkinFace();
        acc.save();
        return acc;
    }

    private static void removeRenamedAccountDuplicate(String uuid, String currentName) {
        if (uuid == null || uuid.isEmpty() || "00000000-0000-0000-0000-000000000000".equals(uuid)) return;
        for (String existingName : PojavProfile.getAllProfilesList()) {
            if (existingName.equals(currentName)) continue;
            MinecraftAccount existing = MinecraftAccount.load(existingName);
            if (existing != null && existing.isMicrosoft && uuid.equalsIgnoreCase(existing.profileId)) {
                File oldFile = new File(Tools.DIR_ACCOUNT_NEW, existingName + ".json");
                if (oldFile.exists()) oldFile.delete();
            }
        }
    }

    public String acquireAccessToken(boolean isRefresh, String authcode) throws IOException, JSONException {
        if (authcode == null || authcode.isEmpty()) {
            throw new IOException("Missing OAuth code/refresh token");
        }
        boolean legacy = isLegacyClient();
        URL url = new URL(legacy ? LEGACY_TOKEN_URL : V2_TOKEN_URL);
        Log.i("MicrosoftLogin", "Acquiring Microsoft OAuth token (isRefresh=" + isRefresh + ", v2=" + (!legacy) + ")");

        String formData;
        if (legacy) {
            formData = convertToFormData(
                    "client_id", LEGACY_CLIENT_ID,
                    isRefresh ? "refresh_token" : "code", authcode,
                    "grant_type", isRefresh ? "refresh_token" : "authorization_code",
                    "redirect_url", DESKTOP_REDIRECT,
                    "scope", "service::user.auth.xboxlive.com::MBI_SSL"
            );
        } else if (isRefresh) {
            formData = convertToFormData(
                    "client_id", mClientId,
                    "refresh_token", authcode,
                    "grant_type", "refresh_token",
                    "scope", V2_SCOPE
            );
        } else {
            formData = convertToFormData(
                    "client_id", mClientId,
                    "code", authcode,
                    "grant_type", "authorization_code",
                    "redirect_uri", DESKTOP_REDIRECT,
                    "scope", V2_SCOPE
            );
        }

        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            byte[] payload = formData.getBytes(StandardCharsets.UTF_8);
            conn.setConnectTimeout(HTTP_CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(HTTP_READ_TIMEOUT_MS);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setRequestProperty("charset", "utf-8");
            conn.setRequestProperty("Content-Length", Integer.toString(payload.length));
            conn.setRequestMethod("POST");
            conn.setUseCaches(false);
            conn.setDoInput(true);
            conn.setDoOutput(true);
            conn.connect();
            try (OutputStream wr = conn.getOutputStream()) {
                wr.write(payload);
            }
            if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
                msRefreshToken = jo.optString("refresh_token", isRefresh ? authcode : "");
                return jo.getString("access_token");
            } else {
                throw getResponseThrowable(conn);
            }
        } finally {
            conn.disconnect();
        }
    }

    private String acquireXBLToken(String accessToken) throws IOException, JSONException {
        URL url = new URL(xblAuthUrl);

        JSONObject data = new JSONObject();
        JSONObject properties = new JSONObject();
        properties.put("AuthMethod", "RPS");
        properties.put("SiteName", "user.auth.xboxlive.com");
        // Azure OAuth v2 tokens require the "d=" prefix; legacy Live client tokens must be bare.
        properties.put("RpsTicket", isLegacyClient() ? accessToken : ("d=" + accessToken));
        data.put("Properties", properties);
        data.put("RelyingParty", "http://auth.xboxlive.com");
        data.put("TokenType", "JWT");

        String req = data.toString();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            setCommonProperties(conn, req);
            conn.connect();

            try (OutputStream wr = conn.getOutputStream()) {
                wr.write(req.getBytes(StandardCharsets.UTF_8));
            }
            if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
                return jo.getString("Token");
            } else {
                throw getResponseThrowable(conn);
            }
        } finally {
            conn.disconnect();
        }
    }

    /** @return [uhs, token] */
    private @NonNull String[] acquireXsts(String xblToken) throws IOException, JSONException {
        URL url = new URL(xstsAuthUrl);

        JSONObject data = new JSONObject();
        JSONObject properties = new JSONObject();
        properties.put("SandboxId", "RETAIL");
        properties.put("UserTokens", new JSONArray(Collections.singleton(xblToken)));
        data.put("Properties", properties);
        data.put("RelyingParty", "rp://api.minecraftservices.com/");
        data.put("TokenType", "JWT");

        String req = data.toString();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            setCommonProperties(conn, req);
            conn.connect();

            try (OutputStream wr = conn.getOutputStream()) {
                wr.write(req.getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
                String uhs = jo.getJSONObject("DisplayClaims").getJSONArray("xui").getJSONObject(0).getString("uhs");
                String token = jo.getString("Token");
                return new String[]{uhs, token};
            } else if (code == 401) {
                InputStream errStream = conn.getErrorStream();
                String responseContents = errStream != null ? Tools.read(errStream) : "";
                long xerr = -1;
                if (!responseContents.isEmpty()) {
                    try {
                        JSONObject jo = new JSONObject(responseContents);
                        xerr = jo.optLong("XErr", -1);
                    } catch (JSONException ignored) {}
                }
                Integer locale_id = XSTS_ERRORS.get(xerr);
                if (locale_id != null) {
                    throw new PresentedException(new RuntimeException("XSTS 401 XErr=" + xerr), locale_id);
                }
                throw new PresentedException(new RuntimeException("XSTS 401 XErr=" + xerr), R.string.xerr_unknown, xerr);
            } else {
                throw getResponseThrowable(conn);
            }
        } finally {
            conn.disconnect();
        }
    }

    private String acquireMinecraftToken(String xblUhs, String xblXsts) throws IOException, JSONException {
        URL url = new URL(mcLoginUrl);

        JSONObject data = new JSONObject();
        data.put("identityToken", "XBL3.0 x=" + xblUhs + ";" + xblXsts);

        String req = data.toString();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            setCommonProperties(conn, req);
            conn.connect();

            try (OutputStream wr = conn.getOutputStream()) {
                wr.write(req.getBytes(StandardCharsets.UTF_8));
            }

            if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                JSONObject jo = new JSONObject(Tools.read(conn.getInputStream()));
                long expiresInSec = jo.optLong("expires_in", 86400L);
                expiresAt = System.currentTimeMillis() + Math.max(300L, expiresInSec - 300L) * 1000L;
                mcToken = jo.getString("access_token");
                return mcToken;
            } else {
                throw getResponseThrowable(conn);
            }
        } finally {
            conn.disconnect();
        }
    }

    private void fetchOwnedItems(String mcAccessToken) throws IOException {
        if (hasProfile) return;
        URL url = new URL(mcStoreUrl);
        String s = "";

        for (int retryCount = 0; retryCount < 5; ++retryCount) {
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            try {
                conn.setConnectTimeout(HTTP_CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(HTTP_READ_TIMEOUT_MS);
                conn.setRequestProperty("Authorization", "Bearer " + mcAccessToken);
                conn.setUseCaches(false);
                conn.connect();
                if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                    s = Tools.read(conn.getInputStream());
                    break;
                } else if (retryCount == 4) {
                    throw getResponseThrowable(conn);
                }
            } finally {
                conn.disconnect();
            }
            try { Thread.sleep(500L * (1L << retryCount)); } catch (InterruptedException ignored) {}
        }
        try {
            String jwtSignature = new JSONObject(s).getString("signature");
            String[] jwtParts = jwtSignature.split("\\.");
            if (jwtParts.length < 2) {
                doesOwnGame = false;
                return;
            }
            String jwtBody = jwtParts[1];
            String signature = new String(Base64.decode(jwtBody, Base64.DEFAULT), StandardCharsets.UTF_8);
            JSONObject jsonSignature = new JSONObject(signature);
            JSONArray entitlements = jsonSignature.getJSONArray("entitlements");
            for (int i = 0; i < entitlements.length(); ++i) {
                switch (entitlements.getString(i)) {
                    case "product_minecraft":
                    case "game_minecraft":
                    case "product_minecraft_bedrock":
                    case "game_minecraft_bedrock":
                    case "product_game_pass_pc":
                    case "product_game_pass_ultimate":
                        doesOwnGame = true;
                        break;
                    default:
                        break;
                }
            }
        } catch (JSONException | IllegalArgumentException e) {
            Log.w("MicrosoftLogin", "Could not verify ownership entitlements; assuming Demo.");
            doesOwnGame = false;
        }
    }

    private void checkMcProfile(String mcAccessToken) throws IOException, JSONException {
        URL url = new URL(mcProfileUrl);

        for (int retryCount = 0; retryCount < 5; ++retryCount) {
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            try {
                conn.setConnectTimeout(HTTP_CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(HTTP_READ_TIMEOUT_MS);
                conn.setRequestProperty("Authorization", "Bearer " + mcAccessToken);
                conn.setUseCaches(false);
                conn.connect();

                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    String s = Tools.read(conn.getInputStream());
                    JSONObject jsonObject = new JSONObject(s);
                    String name = (String) jsonObject.get("name");
                    String uuid = (String) jsonObject.get("id");
                    String uuidDashes = uuid.replaceFirst(
                            "(\\p{XDigit}{8})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}+)", "$1-$2-$3-$4-$5"
                    );
                    doesOwnGame = true;
                    hasProfile = true;
                    Log.i("MicrosoftLogin", "Profile verified for user: " + name);
                    mcName = name;
                    mcUuid = uuidDashes;
                    break;
                } else if (code == 404) {
                    hasProfile = false;
                    break;
                } else if (code == 401) {
                    throw getResponseThrowable(conn);
                } else if (retryCount == 4) {
                    throw getResponseThrowable(conn);
                }
            } finally {
                conn.disconnect();
            }
            try { Thread.sleep(500L * (1L << retryCount)); } catch (InterruptedException ignored) {}
        }
    }

    private void notifyProgress(@Nullable ProgressListener listener, int step) {
        if (listener != null) {
            Tools.runOnUiThread(() -> listener.onLoginProgress(step));
        }
        ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE_MICROSOFT, step * 20);
    }

    private static void setCommonProperties(HttpURLConnection conn, String formData) {
        conn.setConnectTimeout(HTTP_CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(HTTP_READ_TIMEOUT_MS);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("charset", "utf-8");
        try {
            conn.setRequestProperty("Content-Length", Integer.toString(formData.getBytes(StandardCharsets.UTF_8).length));
            conn.setRequestMethod("POST");
        } catch (ProtocolException e) {
            Log.e("MicrosoftAuth", e.toString());
        }
        conn.setUseCaches(false);
        conn.setDoInput(true);
        conn.setDoOutput(true);
    }

    private static String convertToFormData(String... data) throws UnsupportedEncodingException {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < data.length; i += 2) {
            if (builder.length() > 0) builder.append("&");
            builder.append(URLEncoder.encode(data[i], "UTF-8"))
                    .append("=")
                    .append(URLEncoder.encode(data[i + 1], "UTF-8"));
        }
        return builder.toString();
    }

    private RuntimeException getResponseThrowable(HttpURLConnection conn) throws IOException {
        int code = conn.getResponseCode();
        String msg = conn.getResponseMessage();
        String errBody = "";
        try {
            InputStream es = conn.getErrorStream();
            if (es != null) errBody = Tools.read(es);
        } catch (Exception ignored) {}
        Log.w("MicrosoftLogin", "Auth error HTTP " + code + ": " + msg);
        if (code == 429) {
            return new PresentedException(R.string.microsoft_login_retry_later);
        }
        if (errBody.contains("invalid_grant")) {
            return new RuntimeException("Tu sesión de Microsoft venció. Volvé a iniciar sesión.");
        }
        return new RuntimeException("HTTP " + code + " (" + msg + ")");
    }
}
