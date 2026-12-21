package com.brunosong.springai.research;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;

/** 모델이 준 URL 로 서버가 요청을 보내기 전에 검사한다 (SSRF 막기) */
final class UrlGuard {

    private UrlGuard() {}

    static void check(String url) throws IOException {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new IOException("URL 형식이 틀렸다: " + url);
        }

        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new IOException("http, https 만 읽는다: " + url);
        }
        String host = uri.getHost();
        if (host == null) {
            throw new IOException("호스트가 없다: " + url);
        }

        // 이름이 아니라 "실제로 접속할 IP" 로 판단한다. evil.com 이 127.0.0.1 을 가리킬 수도 있다.
        for (InetAddress addr : InetAddress.getAllByName(host)) {
            if (addr.isLoopbackAddress()       // 127.0.0.1, ::1
                    || addr.isSiteLocalAddress()   // 10.x, 172.16~31.x, 192.168.x
                    || addr.isLinkLocalAddress()   // 169.254.x (클라우드 메타데이터 주소 포함)
                    || addr.isAnyLocalAddress()    // 0.0.0.0
                    || addr.isMulticastAddress()
                    || isIpv6UniqueLocal(addr)) {  // fc00::/7
                throw new IOException("내부 주소는 읽지 않는다: " + host + " → " + addr.getHostAddress());
            }
        }
    }

    private static boolean isIpv6UniqueLocal(InetAddress addr) {
        return addr instanceof Inet6Address && (addr.getAddress()[0] & 0xfe) == 0xfc;
    }
}
