package com.gongwonchong.friendpost;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 웹에서 IIS가 하던 일: 정해 둔 네이버 주소 다섯 개만 대신 받는다. 로그인 쿠키는 보내지 않는다(로그인한 아이디를 알아보는 myId만 예외). */
final class Naver {
    private static final String ID = "([A-Za-z0-9_-]{2,40})";
    private static final Pattern RSS = Pattern.compile("naver/rss/" + ID + "\\.xml");
    private static final Pattern LIST = Pattern.compile("naver/list/" + ID + "/(\\d{1,4})");
    private static final Pattern COUNT = Pattern.compile("naver/count/" + ID + "/(\\d{1,4})");
    private static final Pattern INFO = Pattern.compile("naver/info/" + ID + "/(\\d{1,20})");
    private static final Pattern COMMENTS = Pattern.compile("naver/comments/(\\d{1,20})/(\\d{1,20})/(\\d{1,2})");
    private static final int MAX_BYTES = 8 * 1024 * 1024;

    static final class Reply {
        final int status;
        final String text;

        Reply(int status, String text) {
            this.status = status;
            this.text = text;
        }
    }

    private Naver() { }

    /** 허용한 주소가 아니면 null */
    static String address(String path) {
        Matcher m = RSS.matcher(path);
        if (m.matches()) return "https://rss.blog.naver.com/" + m.group(1) + ".xml";
        m = LIST.matcher(path);
        if (m.matches()) {
            return "https://blog.naver.com/PostTitleListAsync.naver?blogId=" + m.group(1) + "&viewdate=&currentPage="
                    + m.group(2) + "&categoryNo=0&parentCategoryNo=0&countPerPage=30";
        }
        m = COUNT.matcher(path);
        if (m.matches()) {
            return "https://m.blog.naver.com/api/blogs/" + m.group(1) + "/post-list?categoryNo=0&itemCount=30&page=" + m.group(2);
        }
        m = INFO.matcher(path);
        if (m.matches()) return "https://m.blog.naver.com/api/blogs/" + m.group(1) + "/posts/" + m.group(2) + "/comments-info";
        m = COMMENTS.matcher(path);
        if (m.matches()) {
            String blogNo = m.group(1);
            return "https://apis.naver.com/commentBox/cbox/web_naver_list_json.json?ticket=blog&pool=blogid&templateId=default&lang=ko"
                    + "&objectId=" + blogNo + "_201_" + m.group(2) + "&groupId=" + blogNo + "&listType=OBJECT&pageType=more&page=" + m.group(3)
                    + "&pageSize=50&indexSize=10&replyPageSize=10&followSize=5&initialize=true&useAltSort=true&sort=NEW&country=&_cv=&userType=&categoryId=";
        }
        return null;
    }

    /** 댓글 목록과 거기에 쓰는 블로그 번호는 네이버 블로그 화면에서 온 요청만 받는다. 설정에서 켰을 때만 부른다 */
    private static boolean needsReferer(String path) {
        return path.startsWith("naver/info/") || path.startsWith("naver/comments/");
    }

    static Reply get(String path, String userAgent) throws IOException {
        String address = address(path);
        if (address == null) return new Reply(404, "");
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", userAgent);
            if (needsReferer(path)) c.setRequestProperty("Referer", "https://m.blog.naver.com/");
            int status = c.getResponseCode();
            if (status != 200) return new Reply(status, "");
            try (InputStream in = c.getInputStream()) {
                return new Reply(200, read(in));
            }
        } finally {
            c.disconnect();
        }
    }

    private static final Pattern MY_BLOG = Pattern.compile("https?://(?:m\\.)?blog\\.naver\\.com/(?:" + ID + "/?(?:\\?.*)?|[^?]*\\?(?:.*&)?blogId=" + ID + "(?:&.*)?)");
    private static final Pattern MOVE = Pattern.compile("location(?:\\.href)?\\s*=\\s*['\"]([^'\"]+)['\"]|location\\.replace\\(\\s*['\"]([^'\"]+)['\"]");

    /** 내 블로그 주소에서 아이디를 꺼낸다. 아니면 빈 글자 */
    static String idIn(String url) {
        Matcher m = MY_BLOG.matcher(url);
        if (!m.matches()) return "";
        return m.group(1) != null ? m.group(1) : m.group(2);
    }

    /** 로그인한 사람의 블로그 아이디. 네이버의 '내 블로그' 주소가 넘겨 주는 곳을 보고 안다. 알 수 없으면 빈 글자 */
    static String myId(String cookies, String userAgent) throws IOException {
        URL from = new URL("https://blog.naver.com/MyBlog.naver"); // 로그인 쿠키는 이 주소로만 보낸다
        HttpURLConnection c = (HttpURLConnection) from.openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", userAgent);
            c.setRequestProperty("Cookie", cookies);
            int status = c.getResponseCode();
            String to = status >= 300 && status < 400 ? c.getHeaderField("Location") : null;
            if (status == 200) {
                try (InputStream in = c.getInputStream()) {
                    Matcher m = MOVE.matcher(read(in));
                    if (m.find()) to = m.group(1) != null ? m.group(1) : m.group(2);
                }
            }
            return to == null ? "" : idIn(new URL(from, to).toString());
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0; ) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BYTES) throw new IOException("too large");
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
