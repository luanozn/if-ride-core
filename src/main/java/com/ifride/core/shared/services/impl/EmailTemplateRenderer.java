package com.ifride.core.shared.services.impl;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class EmailTemplateRenderer {

    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public String render(String templateName, Map<String, String> vars) {
        String html = cache.computeIfAbsent(templateName, this::load);
        for (var e : vars.entrySet()) {
            html = html.replace("{{" + e.getKey() + "}}", escapeHtml(e.getValue()));
        }
        return html;
    }

    private String load(String name) {
        try (var in = new ClassPathResource("templates/email/" + name + ".html").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Template não encontrado: " + name, e);
        }
    }

    private String escapeHtml(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}