/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest.pages;

import java.io.ByteArrayInputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

/**
 * A GET request to another REST endpoint, made inside the current request. It keeps the
 * headers of the outer request (so authentication and locale stay the same), but has its
 * own path, query string, parameters and attributes. Only the attributes named in
 * {@code sharedAttributes} (the DSpace Context) are taken from the outer request.
 */
public class InternalRequest extends HttpServletRequestWrapper {

    private final String path;
    private final String queryString;
    private final Map<String, String[]> parameters;
    private final Map<String, Object> attributes = new HashMap<>();

    /**
     * @param outer            the request being handled
     * @param pathAndQuery     path below the context path, e.g. {@code /api/core/items/x?embed=y}
     * @param sharedAttributes attributes of the outer request the inner request sees
     */
    public InternalRequest(HttpServletRequest outer, String pathAndQuery, List<String> sharedAttributes) {
        super(outer);
        int q = pathAndQuery.indexOf('?');
        this.path = q < 0 ? pathAndQuery : pathAndQuery.substring(0, q);
        this.queryString = q < 0 ? null : pathAndQuery.substring(q + 1);
        this.parameters = parseQuery(queryString);
        for (String name : sharedAttributes) {
            Object value = outer.getAttribute(name);
            if (value != null) {
                attributes.put(name, value);
            }
        }
    }

    private static Map<String, String[]> parseQuery(String query) {
        Map<String, List<String>> values = new LinkedHashMap<>();
        if (query != null && !query.isEmpty()) {
            for (String pair : query.split("&")) {
                if (pair.isEmpty()) {
                    continue;
                }
                int eq = pair.indexOf('=');
                String name = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
                String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                values.computeIfAbsent(name, k -> new ArrayList<>()).add(value);
            }
        }
        Map<String, String[]> result = new LinkedHashMap<>();
        values.forEach((k, v) -> result.put(k, v.toArray(new String[0])));
        return Collections.unmodifiableMap(result);
    }

    @Override
    public String getMethod() {
        return "GET";
    }

    @Override
    public DispatcherType getDispatcherType() {
        return DispatcherType.REQUEST;
    }

    @Override
    public String getRequestURI() {
        return getContextPath() + path;
    }

    @Override
    public StringBuffer getRequestURL() {
        HttpServletRequest outer = (HttpServletRequest) getRequest();
        StringBuffer url = new StringBuffer();
        url.append(outer.getScheme()).append("://").append(outer.getServerName());
        int port = outer.getServerPort();
        if (port > 0 && !(port == 80 && "http".equals(outer.getScheme()))
            && !(port == 443 && "https".equals(outer.getScheme()))) {
            url.append(':').append(port);
        }
        return url.append(getRequestURI());
    }

    @Override
    public String getServletPath() {
        return path;
    }

    @Override
    public String getPathInfo() {
        return null;
    }

    @Override
    public String getQueryString() {
        return queryString;
    }

    @Override
    public String getParameter(String name) {
        String[] values = parameters.get(name);
        return values == null || values.length == 0 ? null : values[0];
    }

    @Override
    public Map<String, String[]> getParameterMap() {
        return parameters;
    }

    @Override
    public Enumeration<String> getParameterNames() {
        return Collections.enumeration(parameters.keySet());
    }

    @Override
    public String[] getParameterValues(String name) {
        return parameters.get(name);
    }

    @Override
    public Object getAttribute(String name) {
        return attributes.get(name);
    }

    @Override
    public Enumeration<String> getAttributeNames() {
        return Collections.enumeration(new ArrayList<>(attributes.keySet()));
    }

    @Override
    public void setAttribute(String name, Object value) {
        if (value == null) {
            attributes.remove(name);
        } else {
            attributes.put(name, value);
        }
    }

    @Override
    public void removeAttribute(String name) {
        attributes.remove(name);
    }

    @Override
    public String getContentType() {
        return null;
    }

    @Override
    public int getContentLength() {
        return 0;
    }

    @Override
    public long getContentLengthLong() {
        return 0;
    }

    @Override
    public ServletInputStream getInputStream() {
        ByteArrayInputStream empty = new ByteArrayInputStream(new byte[0]);
        return new ServletInputStream() {
            @Override
            public boolean isFinished() {
                return true;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener readListener) {
                throw new UnsupportedOperationException("Internal requests have no body");
            }

            @Override
            public int read() {
                return empty.read();
            }
        };
    }
}
