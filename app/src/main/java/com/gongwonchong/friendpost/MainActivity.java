package com.gongwonchong.friendpost;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 피드 화면(list)은 앱에 든 HTML이고, 그 위에 네이버 화면(panel)을 겹쳐 연다.
 * Bridge는 피드 화면에만 붙인다. 네이버 페이지에서는 앱 기능을 부를 수 없다.
 */
public class MainActivity extends Activity {
    /** 앱에 든 파일을 여는 가짜 주소. 실제로 접속하지 않는다. 바꾸면 저장된 이웃 목록이 보이지 않게 된다 */
    private static final String HOST = "appassets.androidplatform.net";
    private static final int PICK_FILE = 1;
    private static final int SAVE_FILE = 2;
    private static final int NOTICE_MS = 6000;

    /** 네이버 화면을 쓰는 방식 */
    private enum Use { POST, PICK, BROWSE }

    private final ExecutorService net = Executors.newFixedThreadPool(6);
    private final Map<WebView, String> asked = new WeakHashMap<>(); // 화면마다 마지막으로 열라고 한 주소
    private final Map<WebView, Boolean> loggedIn = new WeakHashMap<>(); // 그 주소를 열 때 로그인돼 있었는지

    private final Set<WebView> fresh = new HashSet<>(); // 새 글을 여는 중인 화면

    private String userAgent;
    private WebView list;
    private LinearLayout panel;
    private WebView read;
    private WebView comment;
    private WebView editor;
    private TextView title;
    private ProgressBar progress;
    private LinearLayout notice;
    private LinearLayout bar;
    private final Map<WebView, Button> tabs = new HashMap<>(); // 지금 글에서 오갈 수 있는 화면과 그 버튼

    private Use use = Use.BROWSE;
    private static final String BLOG_APP = "com.nhn.android.blog";
    private boolean keepPick; // 이웃을 담은 뒤 다시 열면 보던 목록을 이어서 보여준다
    private WebView lastPick;
    private JSONObject post = new JSONObject(); // 열어 둔 글
    private ValueCallback<Uri[]> fileCallback;
    private String saveText;
    private boolean restarting;
    private static long lastCrash;
    private final Runnable hideNotice = () -> notice.setVisibility(View.GONE);

    // ---------- 시작과 끝 ----------
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.blue));
        list = makeList();
        root.addView(list, fill());
        panel = makePanel();
        panel.setVisibility(View.GONE);
        root.addView(panel, fill());
        setContentView(root);
        fitScreen(root);
        list.loadUrl("https://" + HOST + "/index.html");
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush(); // 네이버 로그인을 바로 저장한다
    }

    @Override
    protected void onDestroy() {
        net.shutdownNow();
        for (WebView w : new WebView[] {list, read, comment, editor}) {
            ((ViewGroup) w.getParent()).removeView(w);
            w.destroy();
        }
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration now) {
        super.onConfigurationChanged(now);
        callPage("applyTheme()");
    }

    /** 상태 줄, 아래쪽 버튼 줄, 키보드에 화면이 가리지 않게 한다 */
    private void fitScreen(View root) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return; // 예전 버전은 시스템이 맞춰 준다
        getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((v, all) -> {
            Insets i = all.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (panel.getVisibility() == View.VISIBLE) {
            WebView w = shown();
            if ((w != editor || use == Use.PICK) && w.canGoBack()) w.goBack(); else leavePanel();
            return;
        }
        list.evaluateJavascript("goBack()", (handled) -> { if (!"true".equals(handled)) moveTaskToBack(true); });
    }

    // ---------- 피드 화면 ----------
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private WebView makeList() {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        userAgent = s.getUserAgentString();
        w.setBackgroundColor(getColor(R.color.blue));
        w.addJavascriptInterface(new Bridge(), "Android");
        w.setWebChromeClient(new Files());
        w.setWebViewClient(new Client() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !HOST.equals(r.getUrl().getHost()); // 앱 기능이 붙은 화면이라 다른 사이트로 넘어가지 못하게 한다
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return HOST.equals(r.getUrl().getHost()) ? asset(r.getUrl().getPath()) : null;
            }
        });
        return w;
    }

    private WebResourceResponse asset(String path) {
        String name = path == null ? "" : path.substring(1);
        String type = name.endsWith(".html") ? "text/html" : name.endsWith(".js") ? "text/javascript" : name.endsWith(".css") ? "text/css" : "";
        if (!type.isEmpty()) {
            try {
                return new WebResourceResponse(type, "utf-8", getAssets().open(name));
            } catch (IOException e) {
                // 아래에서 없는 파일로 답한다
            }
        }
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
    }

    private void callPage(String js) {
        runOnUiThread(() -> { if (!isDestroyed()) list.evaluateJavascript(js, null); });
    }

    /** 피드 화면의 JS가 부르는 기능. 다른 스레드에서 불린다 */
    private final class Bridge {
        @JavascriptInterface
        public void get(int id, String path) {
            net.execute(() -> {
                Naver.Reply r;
                try {
                    r = Naver.get(path, userAgent);
                } catch (IOException e) {
                    r = new Naver.Reply(0, "");
                }
                callPage("naverReply(" + id + "," + r.status + "," + JSONObject.quote(r.text) + ")");
            });
        }

        @JavascriptInterface
        public void openPost(String json) {
            runOnUiThread(() -> showPost(json));
        }

        @JavascriptInterface
        public void closePost() {
            runOnUiThread(() -> { if (panel.getVisibility() == View.VISIBLE) closePanel(); });
        }

        /** pick이면 화면에 있는 이웃을 담는 버튼을 함께 보여준다 */
        @JavascriptInterface
        public void browse(String url, String name) {
            if (isNaver(Uri.parse(url))) runOnUiThread(() -> showBrowse(url, name));
        }

        /** 이웃을 담을 네이버 목록. 그룹은 PC용 화면에만 나와서 그것부터 연다 */
        @JavascriptInterface
        public void pick(String pcUrl, String mobileUrl) {
            if (isNaver(Uri.parse(pcUrl)) && isNaver(Uri.parse(mobileUrl))) runOnUiThread(() -> showPick(pcUrl, mobileUrl));
        }

        @JavascriptInterface
        public void notice(String text, String action) {
            runOnUiThread(() -> showNotice(text, action));
        }

        @JavascriptInterface
        public void save(String name, String text) {
            runOnUiThread(() -> startSave(name, text));
        }

        /** 네이버 블로그 앱이 설치되어 있고 쓸 수 있는지 */
        @JavascriptInterface
        public boolean hasBlogApp() {
            try {
                return getPackageManager().getApplicationInfo(BLOG_APP, 0).enabled;
            } catch (PackageManager.NameNotFoundException e) {
                return false;
            }
        }

        /** 앱 스토어에서 네이버 블로그 앱을 보여준다 */
        @JavascriptInterface
        public void installBlogApp() {
            runOnUiThread(() -> openOutside(Uri.parse("https://play.google.com/store/apps/details?id=" + BLOG_APP)));
        }

        /** 네이버에 로그인되어 있는지와 그 아이디를 naverAccount로 알려준다 */
        @JavascriptInterface
        public void account() {
            net.execute(() -> {
                String cookies = CookieManager.getInstance().getCookie("https://blog.naver.com");
                if (!isLoggedIn()) {
                    callPage("naverAccount(false, '')");
                    return;
                }
                callPage("naverAccount(true, '')"); // 아이디를 받는 동안에도 로그아웃 버튼은 보이게 한다
                String id = "";
                try {
                    id = Naver.myId(cookies, desktopAgent());
                } catch (IOException | IllegalArgumentException e) {
                    // 아이디를 모르면 로그인됐다고만 보여준다
                }
                if (isLoggedIn()) callPage("naverAccount(true, " + JSONObject.quote(id) + ")");
            });
        }

        @JavascriptInterface
        public void logout() {
            runOnUiThread(() -> CookieManager.getInstance().removeAllCookies((ok) -> {
                CookieManager.getInstance().flush();
                account();
                toast("네이버에서 로그아웃했어요.");
            }));
        }

        @JavascriptInterface
        public boolean dark() {
            return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        }

        @JavascriptInterface
        public String version() {
            return BuildConfig.VERSION_NAME;
        }
    }

    // ---------- 네이버 화면 ----------
    private LinearLayout makePanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackgroundColor(getColor(R.color.blue));
        p.setClickable(true); // 뒤에 있는 피드가 눌리지 않게

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton back = new ImageButton(this, null, android.R.attr.borderlessButtonStyle);
        back.setImageResource(R.drawable.ic_back);
        back.setContentDescription("뒤로");
        back.setOnClickListener(v -> leavePanel());
        top.addView(back, new LinearLayout.LayoutParams(dp(52), dp(52)));
        title = new TextView(this);
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(16);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(dp(4), 0, dp(16), 0);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        p.addView(top);

        FrameLayout pages = new FrameLayout(this);
        read = makeNaver();
        comment = makeNaver();
        comment.setVisibility(View.GONE);
        editor = makeNaver();
        editor.setVisibility(View.GONE);
        editor.getSettings().setUserAgentString(desktopAgent());
        pages.addView(read, fill());
        pages.addView(comment, fill());
        pages.addView(editor, fill());
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pages.addView(progress, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4), Gravity.TOP));
        p.addView(pages, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        notice = new LinearLayout(this);
        notice.setGravity(Gravity.CENTER_VERTICAL);
        notice.setBackgroundColor(getColor(R.color.notice));
        notice.setVisibility(View.GONE);
        p.addView(notice);

        bar = new LinearLayout(this);
        p.addView(bar);
        return p;
    }

    @SuppressLint("SetJavaScriptEnabled")
    private WebView makeNaver() {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setUseWideViewPort(true); // PC용인 전체 댓글 관리 페이지도 화면 너비에 맞춘다
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        w.setWebChromeClient(new Files() {
            @Override
            public void onProgressChanged(WebView v, int percent) {
                if (v == shown()) showProgress(v);
            }
        });
        w.setWebViewClient(new Client() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri url = r.getUrl();
                if (!r.isForMainFrame() || isNaver(url)) return false;
                Uri safe = url.buildUpon().scheme("https").build();
                if ("http".equals(url.getScheme()) && isNaver(safe)) { // 네이버가 http 주소로 넘겨도 앱 안에서 이어서 연다
                    v.loadUrl(safe.toString());
                    return true;
                }
                // 글에 걸린 다른 사이트는 브라우저로 연다. 네이버 앱을 띄우려는 주소는 무시한다
                if ("https".equals(url.getScheme()) || "http".equals(url.getScheme())) openOutside(url);
                return true;
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap icon) {
                loggedIn.put(v, isLoggedIn());
            }

            @Override
            public void onPageCommitVisible(WebView v, String url) {
                v.setAlpha(1);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                v.setAlpha(1);
                if (fresh.remove(v)) v.clearHistory(); // 뒤로 가기가 앞에 본 글이 아니라 목록으로 가게 한다
            }
        });
        return w;
    }

    /** 휴대폰으로 접속하면 네이버가 모바일 블로그로 넘겨 편집기가 열리지 않으므로, 글 편집만 PC 화면으로 받는다 */
    private String desktopAgent() {
        Matcher m = Pattern.compile("Chrome/[\\d.]+").matcher(userAgent);
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                + (m.find() ? m.group() : "Chrome/120.0.0.0") + " Safari/537.36";
    }

    private static boolean isNaver(Uri url) {
        String host = url.getHost();
        return "https".equals(url.getScheme()) && host != null && (host.equals("naver.com") || host.endsWith(".naver.com"));
    }

    private static boolean isLoggedIn() {
        String cookies = CookieManager.getInstance().getCookie("https://blog.naver.com");
        return cookies != null && cookies.contains("NID_AUT=");
    }

    private void showPost(String json) {
        try {
            post = new JSONObject(json);
            boolean mine = post.getBoolean("mine");
            use = Use.POST;
            title.setText(post.getString("title"));
            bar.removeAllViews();
            tabs.clear();
            if (mine) { // 내 글은 댓글을 보거나 고치려고 고른다
                addTab("댓글", comment);
                addTab("글 편집", editor);
            } else {
                addTab("글", read);
                addTab("댓글", comment);
                if ("todo".equals(post.getString("status"))) {
                    addAction("넘기기", R.color.blue_deep, "panelMark('skip')");
                    addAction("완료", R.color.green, "panelMark('done')");
                } else {
                    addAction("남음으로", R.color.blue_deep, "panelMark(null)");
                }
            }
            keepPick = false;
            asked.remove(editor); // 편집기는 글을 열 때마다 새로 받는다
            panel.setVisibility(View.VISIBLE);
            showTab(mine ? comment : read);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private void showBrowse(String url, String name) {
        use = Use.BROWSE;
        title.setText(name);
        bar.removeAllViews();
        panel.setVisibility(View.VISIBLE);
        keepPick = false;
        asked.remove(read); // 관리 화면은 열 때마다 새로 받는다
        asked.remove(editor);
        show(read, url);
    }

    private void showPick(String pcUrl, String mobileUrl) {
        try {
            post = new JSONObject().put("editUrl", pcUrl).put("url", mobileUrl);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
        use = Use.PICK;
        title.setText("이웃 목록");
        bar.removeAllViews();
        tabs.clear();
        addTab("PC용", editor);
        addTab("휴대폰용", read);
        bar.addView(button("이웃 담기", R.color.green, v -> pickNeighbors()), new LinearLayout.LayoutParams(0, dp(52), 1));
        if (!keepPick) {
            asked.remove(editor);
            asked.remove(read);
        }
        WebView first = keepPick && lastPick == read ? read : editor;
        keepPick = false;
        panel.setVisibility(View.VISIBLE);
        showTab(first);
    }

    private void showTab(WebView w) {
        if (use == Use.PICK) lastPick = w;
        show(w, post.optString(w == read ? "url" : w == comment ? "commentUrl" : "editUrl"));
        for (Map.Entry<WebView, Button> t : tabs.entrySet()) {
            boolean on = t.getKey() == w;
            t.getValue().setBackgroundColor(getColor(on ? R.color.blue_deep : R.color.blue));
            t.getValue().setSelected(on);
        }
    }

    /** 이미 열려 있는 주소면 읽던 자리와 쓰던 댓글을 그대로 둔다. 그 사이 로그인했으면 다시 받는다 */
    private void show(WebView w, String url) {
        for (WebView other : new WebView[] {read, comment, editor}) {
            other.setVisibility(other == w ? View.VISIBLE : View.GONE);
            if (other != w) other.onPause();
        }
        w.onResume();
        if (!url.equals(asked.get(w))) {
            asked.put(w, url);
            w.stopLoading();
            w.setAlpha(0); // 새 글이 나올 때까지 앞 글을 가린다
            fresh.add(w);
            w.loadUrl(url);
        } else if (loggedIn.containsKey(w) && loggedIn.get(w) != isLoggedIn()) {
            w.reload();
        }
        showProgress(w);
    }

    private void showProgress(WebView w) {
        progress.setProgress(w.getProgress());
        progress.setVisibility(w.getProgress() < 100 ? View.VISIBLE : View.GONE);
    }

    private WebView shown() {
        if (editor.getVisibility() == View.VISIBLE) return editor;
        return comment.getVisibility() == View.VISIBLE ? comment : read;
    }

    /** 글을 고치는 중이면 쓰던 내용을 잃지 않게 물어보고 닫는다 */
    private void leavePanel() {
        if (use != Use.POST || !asked.containsKey(editor)) { // 글 편집을 연 적이 없으면 바로 닫는다
            closePanel();
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("글 편집을 닫을까요? 저장하거나 발행하지 않은 내용은 사라질 수 있어요.")
                .setPositiveButton("닫기", (d, which) -> closePanel())
                .setNegativeButton("계속 쓰기", null)
                .show();
    }

    private void closePanel() {
        panel.setVisibility(View.GONE);
        hideNotice.run();
        if (use == Use.POST) asked.remove(editor);
        read.onPause(); // 글 속 동영상 소리가 계속 나지 않게
        comment.onPause();
        editor.onPause();
        callPage("panelClosed()");
    }

    /** 화면의 블로그 링크와 이름을 모아 피드 화면에 넘긴다. 고르는 일은 거기서 한다 */
    private void pickNeighbors() {
        WebView w = shown();
        if (!isNaver(Uri.parse(String.valueOf(w.getUrl())))) return;
        String js;
        try (InputStream in = getAssets().open("pick.js")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] part = new byte[4096];
            for (int n; (n = in.read(part)) > 0; ) out.write(part, 0, n);
            js = out.toString("UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        w.evaluateJavascript(js, (links) -> {
            closePanel();
            keepPick = true; // 이어서 담을 수 있게 보던 쪽을 그대로 둔다
            callPage("pickFrom(" + links + ")"); // evaluateJavascript가 준 JSON이라 그대로 넣어도 안전하다
        });
    }

    /** 메모리가 부족해 웹 화면이 죽어도 앱이 꺼지지 않게 화면을 다시 만든다. 곧바로 또 죽으면 닫는다 */
    private class Client extends WebViewClient {
        @Override
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
            if (restarting) return true; // 화면마다 차례로 불린다
            restarting = true;
            long now = SystemClock.elapsedRealtime();
            boolean again = lastCrash > 0 && now - lastCrash < 60000;
            lastCrash = now;
            if (again) finish(); else recreate();
            return true;
        }
    }

    // ---------- 버튼과 알림 ----------
    /** 설정에서 켰으면 이 글을 네이버 블로그 앱에서 연다. 수정 화면으로 바로 가는 주소는 찾지 못해 글까지만 연다 */
    private boolean openBlogApp() {
        if (!post.optBoolean("blogApp")) return false;
        String id = post.optString("blogId");
        String no = post.optString("logNo");
        String[] urls = {
                "naverblog2://postview?version=1&blogId=" + id + "&logNo=" + no, // 네이버 모바일 블로그의 '앱으로 보기'와 같은 주소
                "https://m.blog.naver.com/" + id + "/" + no
        };
        for (String url : urls) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .addCategory(Intent.CATEGORY_BROWSABLE)
                        .setPackage(BLOG_APP)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return true;
            } catch (ActivityNotFoundException | SecurityException e) {
                // 블로그 앱이 없거나 이 주소를 받지 않는다
            }
        }
        toast("블로그 앱을 열지 못해 여기서 엽니다.");
        return false;
    }

    private void addTab(String text, WebView w) {
        Button b = button(text, R.color.blue, v -> {
            if (use != Use.POST || w != editor || asked.containsKey(editor) || !openBlogApp()) showTab(w);
        });
        bar.addView(b, new LinearLayout.LayoutParams(0, dp(52), 1));
        tabs.put(w, b);
    }

    private void addAction(String text, int color, String js) {
        bar.addView(button(text, color, v -> callPage(js)), new LinearLayout.LayoutParams(0, dp(52), 1.2f));
    }

    private Button button(String text, int color, View.OnClickListener onClick) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(0xFFFFFFFF);
        b.setBackgroundColor(getColor(color));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(4), 0, dp(4), 0);
        b.setOnClickListener(onClick);
        return b;
    }

    private void showNotice(String text, String action) {
        notice.removeCallbacks(hideNotice);
        notice.removeAllViews();
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xFFFFFFFF);
        t.setPadding(dp(16), dp(12), dp(8), dp(12));
        notice.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (!action.isEmpty()) {
            notice.addView(button(action, R.color.notice, v -> {
                hideNotice.run();
                callPage("noticeAction()");
            }), new LinearLayout.LayoutParams(dp(72), dp(48)));
        }
        notice.setVisibility(View.VISIBLE);
        notice.postDelayed(hideNotice, NOTICE_MS);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void openOutside(Uri url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, url).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException e) {
            toast("이 주소를 열 브라우저가 없어요.");
        }
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private static FrameLayout.LayoutParams fill() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    // ---------- 파일 ----------
    /** 백업 불러오기와 댓글에 사진 붙이기에서 파일을 고르게 한다 */
    private class Files extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = callback;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(v == list ? "*/*" : "image/*"); // 백업 파일(.json)의 종류를 모르는 기기가 있어 모두 보여준다
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
            return startForFile(i, PICK_FILE);
        }
    }

    private void startSave(String name, String text) {
        saveText = text;
        startForFile(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, name), SAVE_FILE);
    }

    @SuppressWarnings("deprecation")
    private boolean startForFile(Intent i, int code) {
        try {
            startActivityForResult(i, code);
            return true;
        } catch (ActivityNotFoundException e) {
            fileCallback = null;
            toast("파일을 고를 수 있는 앱이 없어요.");
            return false;
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == PICK_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(picked(result, data));
            fileCallback = null;
        } else if (code == SAVE_FILE && result == RESULT_OK && data != null && data.getData() != null && saveText != null) {
            try (OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt")) {
                out.write(saveText.getBytes(StandardCharsets.UTF_8));
                toast("백업을 저장했어요.");
            } catch (IOException | RuntimeException e) {
                toast("백업을 저장하지 못했어요.");
            }
            saveText = null;
        }
    }

    private static Uri[] picked(int result, Intent data) {
        if (result != RESULT_OK || data == null) return null;
        if (data.getClipData() == null) return data.getData() == null ? null : new Uri[] {data.getData()};
        Uri[] all = new Uri[data.getClipData().getItemCount()];
        for (int n = 0; n < all.length; n++) all[n] = data.getClipData().getItemAt(n).getUri();
        return all;
    }
}
