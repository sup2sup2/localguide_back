package com.masil.global.web;

import jakarta.servlet.http.HttpServletResponse;

public final class Redirects {
    private Redirects() {
    }

    public static void seeOther(HttpServletResponse response, String location) {
        response.setStatus(HttpServletResponse.SC_SEE_OTHER);
        response.setHeader("Location", location);
        response.setHeader("Cache-Control", "no-store");
    }
}
