/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.dspace.app.rest.pages.CapturedResponse;
import org.dspace.app.rest.pages.InternalRequest;
import org.dspace.app.rest.pages.PageRecipes;
import org.dspace.app.rest.utils.ContextUtil;
import org.dspace.core.Context;
import org.dspace.services.RequestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.DispatcherServlet;

/**
 * Page endpoint (prototype): answers, in one response, the REST requests a page of the user
 * interface would otherwise send one by one.
 *
 * <p>{@code GET /api/pages?path=/items/<uuid>&app=true} runs every request of the page's
 * recipe ({@link PageRecipes}) inside this request, through the same controllers, converters
 * and authorization checks as a normal REST call, with one DSpace Context, and returns
 * their responses:</p>
 *
 * <pre>
 * {"path": "/items/…", "resources": [
 *   {"href": "/api/core/items/…?embed=…", "status": 200, "body": {…HAL…}},
 *   {"href": "/api/ldn/notifyrequests/…", "status": 401, "body": {…}}]}
 * </pre>
 *
 * <p>The client uses the responses instead of sending the same requests. Each one is what
 * the visitor would get by sending it: they are made with the visitor's authentication.</p>
 */
@RestController
@RequestMapping("/api/pages")
public class PageRestController {

    private static final Logger log = LogManager.getLogger();

    @Autowired
    private PageRecipes recipes;

    @Autowired
    private DispatcherServlet dispatcherServlet;

    @Autowired
    private RequestService requestService;

    private final ObjectMapper mapper = new ObjectMapper();

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public JsonNode page(@RequestParam("path") String path,
                         @RequestParam(name = "app", defaultValue = "false") boolean app,
                         HttpServletRequest request, HttpServletResponse response) throws SQLException {
        Context context = ContextUtil.obtainContext(request);
        List<String> requests = recipes.requestsFor(context, path, app);

        ObjectNode result = mapper.createObjectNode();
        result.put("path", path);
        ArrayNode resources = result.putArray("resources");
        try {
            for (String href : requests) {
                resources.add(run(request, response, href));
            }
        } finally {
            // Inner requests replaced the request DSpace code sees as the current one
            requestService.startRequest(request, response);
        }
        return result;
    }

    private ObjectNode run(HttpServletRequest outer, HttpServletResponse outerResponse, String href) {
        InternalRequest inner = new InternalRequest(outer, href, List.of(ContextUtil.DSPACE_CONTEXT));
        CapturedResponse captured = new CapturedResponse(outerResponse);
        ObjectNode resource = mapper.createObjectNode();
        resource.put("href", href);
        try {
            // Code that reads the current request (projections, embeds) must see the inner one
            requestService.startRequest(inner, captured);
            dispatcherServlet.service(inner, captured);
            resource.put("status", captured.getStatus());
            byte[] body = captured.getBody();
            if (body.length > 0) {
                resource.set("body", mapper.readTree(new String(body, StandardCharsets.UTF_8)));
            } else if (captured.getStatus() >= 400) {
                // sendError() leaves the body to the servlet container's error page; give the
                // client the same fields that page has
                ObjectNode error = resource.putObject("body");
                error.put("status", captured.getStatus());
                error.put("message", captured.getErrorMessage());
                error.put("path", inner.getRequestURI());
            }
        } catch (ServletException | IOException | RuntimeException e) {
            // One failing request must not fail the page: the client sends it again itself
            log.error("Page request {} failed", href, e);
            resource.put("status", HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
        return resource;
    }
}
