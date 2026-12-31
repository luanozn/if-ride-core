package com.ifride.core.shared.utils;

import jakarta.servlet.http.HttpServletRequest;

public class HttpRequestUtils {

    public static String getClientIp(HttpServletRequest request) {
        String cfHeader = request.getHeader("CloudFront-Viewer-Address");
        if (cfHeader != null && !cfHeader.isBlank()) {
            return normalize(extractIpFromCloudFrontHeader(cfHeader));
        }

        String xfHeader = request.getHeader("X-Forwarded-For");
        if (xfHeader == null || xfHeader.isEmpty()) {
            return normalize(request.getRemoteAddr());
        }

        return normalize(xfHeader.split(",")[0].trim());
    }

    /**
     * O header {@code CloudFront-Viewer-Address} vem como {@code <ip>:<porta>} para IPv4
     * (ex.: {@code 203.0.113.5:54321}) ou {@code [<ipv6>]:<porta>} para IPv6
     * (ex.: {@code [2001:db8::1]:54321}).
     */
    private static String extractIpFromCloudFrontHeader(String header) {
        String trimmed = header.trim();
        int lastColon = trimmed.lastIndexOf(':');
        if (lastColon <= 0) {
            return trimmed;
        }
        String ip = trimmed.substring(0, lastColon);
        if (ip.startsWith("[") && ip.endsWith("]")) {
            ip = ip.substring(1, ip.length() - 1);
        }
        return ip;
    }

    private static String normalize(String ip) {
        return "0:0:0:0:0:0:0:1".equals(ip) ? "127.0.0.1" : ip;
    }
}