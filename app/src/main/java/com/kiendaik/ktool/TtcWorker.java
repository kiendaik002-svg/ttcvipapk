package com.kiendaik.ktool;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TtcWorker {

    public interface Listener {
        void onLog(String message);
        void onFinished(String reason);
    }

    private static final String BASE_URL = "https://tuongtaccheo.com";
    private static final Pattern IDPOST_PATTERN = Pattern.compile("\"idpost\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern UID_PATTERN = Pattern.compile("\"uid\"\\s*:\\s*\"([^\"]+)\"");

    private final Context context;
    private final String token;
    private final boolean isVip;
    private final int delaySec;
    private final Listener listener;
    private volatile boolean running = true;

    public TtcWorker(Context context, String token, boolean isVip, int delaySec, Listener listener) {
        this.context = context.getApplicationContext();
        this.token = token == null ? "" : token.trim();
        this.isVip = isVip;
        this.delaySec = Math.max(2, delaySec);
        this.listener = listener;
        ensureCookieManager();
    }

    private void ensureCookieManager() {
        if (CookieHandler.getDefault() == null) {
            CookieManager manager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
            CookieHandler.setDefault(manager);
        }
    }

    public void stop() {
        running = false;
        FollowAccessibilityService svc = FollowAccessibilityService.getInstance();
        if (svc != null) {
            svc.disarmFollowAction();
        }
    }

    public void runLoop() {
        try {
            if (token.isEmpty()) {
                listener.onFinished("Token trống. Vui lòng nhập token TTC.");
                return;
            }

            listener.onLog("Đang đăng nhập token TTC...");
            String loginUrl = BASE_URL + "/logintoken.php?access_token=" + urlEncode(token);
            String loginResp = httpGet(loginUrl);

            if (!isLoginSuccess(loginResp)) {
                String detail = (loginResp == null || loginResp.trim().isEmpty())
                        ? "Không nhận được phản hồi từ máy chủ."
                        : truncate(loginResp.trim(), 120);
                listener.onFinished("Token không hợp lệ hoặc đăng nhập thất bại (" + detail + ")");
                return;
            }

            listener.onLog("Đăng nhập thành công. Bắt đầu lấy job...");

            int doneCount = 0;
            while (running) {
                String jobUrl = isVip
                        ? BASE_URL + "/tiktok/kiemtien/subcheo/getpost.php"
                        : BASE_URL + "/tiktok/kiemtien/subcheo/getpost.php";
                String jobsResp = httpGet(jobUrl);
                List<String> uids = extractUids(jobsResp);

                if (uids.isEmpty()) {
                    listener.onLog("Chưa có job mới, đợi 6 giây...");
                    sleepInterruptible(6000L);
                    continue;
                }

                for (String uid : uids) {
                    if (!running) break;

                    FollowAccessibilityService svc = FollowAccessibilityService.getInstance();
                    if (svc == null) {
                        listener.onFinished("Dịch vụ Trợ năng chưa bật!");
                        return;
                    }

                    listener.onLog("Mở profile TikTok: " + uid);
                    svc.armFollowAction();
                    openTikTokProfile(uid);

                    long deadline = SystemClock.elapsedRealtime() + 9000L;
                    while (running && !svc.isFollowClicked() && SystemClock.elapsedRealtime() < deadline) {
                        SystemClock.sleep(250L);
                    }
                    svc.disarmFollowAction();

                    if (!running) break;

                    if (svc.isFollowClicked()) {
                        SystemClock.sleep(1200L);
                        String nhanUrl = BASE_URL + "/tiktok/kiemtien/subcheo/nhantien.php?id=" + urlEncode(uid);
                        String nhanResp = httpGet(nhanUrl);
                        doneCount++;
                        boolean ok = nhanResp != null
                                && (nhanResp.contains("200") || nhanResp.toLowerCase().contains("success"));
                        listener.onLog("Job #" + doneCount + " (" + uid + "): "
                                + (ok ? "Nhận tiền OK" : "Đã follow, chờ duyệt"));
                    } else {
                        listener.onLog("Bỏ qua " + uid + " (không tìm thấy nút Follow)");
                    }

                    sleepInterruptible(delaySec * 1000L);
                }
            }
            listener.onFinished("Đã dừng tool. Tổng hoàn thành: " + doneCount);
        } catch (Exception e) {
            listener.onFinished("Lỗi: " + e.getMessage());
        }
    }

    private boolean isLoginSuccess(String resp) {
        if (resp == null || resp.isEmpty()) return false;
        String normalized = resp.replaceAll("\\s+", "").toLowerCase();
        return normalized.contains("\"status\":\"success\"")
                || normalized.contains("\"success\":true")
                || normalized.contains("đăngnhậpthànhcông");
    }

    private void openTikTokProfile(String uidOrUser) {
        String clean = uidOrUser.startsWith("@") ? uidOrUser.substring(1) : uidOrUser;
        Uri uri = Uri.parse("https://www.tiktok.com/@" + clean);
        Intent intent = new Intent(Intent.ACTION_VIEW, uri);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    private List<String> extractUids(String json) {
        List<String> list = new ArrayList<>();
        if (json == null || json.isEmpty()) return list;

        Matcher m1 = IDPOST_PATTERN.matcher(json);
        while (m1.find()) {
            list.add(m1.group(1));
        }
        if (!list.isEmpty()) return list;

        Matcher m2 = UID_PATTERN.matcher(json);
        while (m2.find()) {
            list.add(m2.group(1));
        }
        return list;
    }

    private String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");

            int code = conn.getResponseCode();
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(
                            code >= 200 && code < 400 ? conn.getInputStream() : conn.getErrorStream(),
                            StandardCharsets.UTF_8),
                    2048);
            StringBuilder sb = new StringBuilder(256);
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String urlEncode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private String truncate(String s, int maxLen) {
        return s.length() <= maxLen ? s : s.substring(0, maxLen) + "...";
    }

    private void sleepInterruptible(long ms) {
        long end = SystemClock.elapsedRealtime() + ms;
        while (running && SystemClock.elapsedRealtime() < end) {
            SystemClock.sleep(200L);
        }
    }
}
