package com.gongwonchong.friendpost;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 웹에서 IIS가 하던 일: 정해 둔 네이버 주소 세 개만 대신 받는다. 로그인 쿠키는 보내지 않는다. */
final class Naver {
    private static final String ID = "([A-Za-z0-9_-]{2,40})";
    private static final Pattern RSS = Pattern.compile("naver/rss/" + ID + "\\.xml");
    private static final Pattern LIST = Pattern.compile("naver/list/" + ID + "/(\\d{1,4})");
    private static final Pattern COUNT = Pattern.compile("naver/count/" + ID + "/(\\d{1,4})");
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
        return null;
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
            int status = c.getResponseCode();
            if (status != 200) return new Reply(status, "");
            try (InputStream in = c.getInputStream()) {
                return new Reply(200, read(in));
            }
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
