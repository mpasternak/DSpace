/**
 * The contents of this file are subject to the license and copyright
 * detailed in the LICENSE and NOTICE files at the root of the source
 * tree and available online at
 *
 * http://www.dspace.org/license/
 */
package org.dspace.app.rest.pages;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.dspace.authorize.service.AuthorizeService;
import org.dspace.content.Bitstream;
import org.dspace.content.Bundle;
import org.dspace.content.Item;
import org.dspace.content.Site;
import org.dspace.content.service.ItemService;
import org.dspace.content.service.SiteService;
import org.dspace.core.Constants;
import org.dspace.core.Context;
import org.dspace.services.ConfigurationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Lists the REST requests a page of the user interface makes, so that the page endpoint can
 * answer them in one response. The URLs have to be the ones dspace-angular builds (same
 * parameters and embeds), otherwise the client cannot match them. A request the recipe
 * misses is not an error: the client then sends it as before.
 *
 * <p>Prototype: the lists are written down from what dspace-angular 10.1 requests for an
 * anonymous visitor.</p>
 */
@Component
public class PageRecipes {

    private static final Pattern ITEM_PATH = Pattern.compile(
        "^/(?:items|entities/[^/]+)/([0-9a-fA-F-]{36})(?:/full)?/?$");

    /** Features dspace-angular checks on the Site object to build its menus. */
    private static final List<String> SITE_FEATURES = List.of(
        "isCommunityAdmin", "administratorOf", "canSubmit", "coarNotifyEnabled", "isCollectionAdmin",
        "canEditItem", "canSeeQA", "canManageGroups", "canViewUsageStatistics", "canSendFeedback",
        "epersonRegistration", "epersonForgotPassword");

    /** Configuration properties dspace-angular reads when it starts. */
    private static final List<String> APP_PROPERTIES = List.of(
        "google.analytics.key", "matomo.enabled", "matomo.request.siteid", "matomo.tracker.url",
        "registration.verification.enabled", "submit.type-bind.field", "websvc.opensearch.enable",
        "websvc.opensearch.svccontext");

    /**
     * Other requests every page of dspace-angular makes (system-wide alert banner, browse
     * indexes for the menu, the Site object for the menus and the footer).
     */
    private static final List<String> APP_REQUESTS = List.of(
        "/api/system/systemwidealerts/search/active",
        "/api/discover/browses?size=9999",
        "/api/core/sites?projection=allLanguages");

    /** Relations shown on the item page, per entity type. */
    private static final Map<String, List<String>> RELATION_LABELS = Map.of(
        "Publication", List.of("isProjectOfPublication", "isOrgUnitOfPublication",
            "isJournalIssueOfPublication"));

    private static final String RELATION_EMBEDS =
        "&embed=leftItem%2Fthumbnail&embed=rightItem%2Fthumbnail&embed=relationshipType";

    /** How many files of the ORIGINAL bundle the item page shows. */
    private static final int SHOWN_FILES = 5;

    @Autowired
    private ItemService itemService;

    @Autowired
    private SiteService siteService;

    @Autowired
    private AuthorizeService authorizeService;

    @Autowired
    private ConfigurationService configurationService;

    /**
     * @param uiPath path of the UI page, e.g. {@code /items/<uuid>} or {@code /home}
     * @param app    also include the requests dspace-angular makes once, when it starts
     * @return paths (below the server context path, with query) of the REST requests, or an
     * empty list for a page without a recipe
     */
    public List<String> requestsFor(Context context, String uiPath, boolean app) throws SQLException {
        List<String> requests = new ArrayList<>();
        if (app) {
            addAppRequests(context, requests);
        }
        String path = uiPath == null ? "" : uiPath.replaceAll("[?#].*$", "");
        if (path.isEmpty() || "/".equals(path) || "/home".equals(path)) {
            addHomeRequests(requests);
        } else {
            Matcher m = ITEM_PATH.matcher(path);
            if (m.matches()) {
                addItemRequests(context, UUID.fromString(m.group(1)), requests);
            }
        }
        return requests;
    }

    private String apiUrl() {
        return configurationService.getProperty("dspace.server.url") + "/api";
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String authorization(String objectUrl, String feature) {
        return "/api/authz/authorizations/search/object?uri=" + enc(objectUrl) + "&feature=" + feature
            + "&embed=feature";
    }

    private void addAppRequests(Context context, List<String> requests) throws SQLException {
        requests.add("/api");
        for (String property : APP_PROPERTIES) {
            requests.add("/api/config/properties/" + property);
        }
        requests.addAll(APP_REQUESTS);
        Site site = siteService.findSite(context);
        if (site != null) {
            String siteUrl = apiUrl() + "/core/sites/" + site.getID();
            for (String feature : SITE_FEATURES) {
                requests.add(authorization(siteUrl, feature));
            }
        }
        requests.add("/api/statistics");
    }

    private void addHomeRequests(List<String> requests) {
        requests.add("/api/discover/search/objects?sort=dc.date.accessioned,DESC&page=0&size=5&dsoType=ITEM"
            + "&embed=thumbnail");
        requests.add("/api/core/communities/search/top?page=0&size=5&sort=dc.title,ASC");
    }

    private void addItemRequests(Context context, UUID uuid, List<String> requests) throws SQLException {
        String id = uuid.toString();
        String itemUrl = apiUrl() + "/core/items/" + id;
        requests.add("/api/core/items/search/findByCustomURL?q=" + id
            + "&embed=owningCollection%2FparentCommunity%2FparentCommunity&embed=relationships"
            + "&embed=version%2Fversionhistory&embed=thumbnail");
        for (String feature : List.of("canViewUsageStatistics", "canEditMetadata", "canCreateVersion")) {
            requests.add(authorization(itemUrl, feature));
        }
        requests.add("/api/core/edititems/search/findModesById?uuid=" + id);
        requests.add("/api/config/correctiontypes/search/findByItem?uuid=" + id);
        requests.add("/api/core/items/" + id + "/version?embed=versionhistory");
        requests.add("/api/core/items/" + id
            + "/bundles?embed=primaryBitstream&embed.size=bitstreams=5&embed=bitstreams%2Fformat");
        requests.add("/api/config/properties/versioning.item.history.include.submitter");
        requests.add("/api/integration/qualityassurancesources/search/byTarget?target=" + id);
        requests.add("/api/ldn/notifyrequests/" + id);
        requests.add("/api/core/items/" + id + "/mappedCollections?page=0&size=5");
        requests.add("/api/config/properties/cc.license.name");
        requests.add("/api/config/properties/cc.license.uri");
        requests.add("/api/core/items/" + id + "/bundles?size=9999&embed=primaryBitstream");
        requests.add("/api/core/items/" + id + "/bundles?size=9999");

        // The rest depends on the item. Read it only if the visitor may see it; otherwise the
        // requests above already carry the answer (401/403/404) the page needs.
        Item item = itemService.find(context, uuid);
        if (item == null || !authorizeService.authorizeActionBoolean(context, item, Constants.READ)) {
            return;
        }
        String entityType = itemService.getEntityTypeLabel(item);
        List<String> labels = entityType == null ? List.of() : RELATION_LABELS.getOrDefault(entityType, List.of());
        for (String label : labels) {
            requests.add("/api/core/relationships/search/byLabel?page=0&size=5&label=" + label + "&dso=" + id
                + RELATION_EMBEDS);
        }
        for (Bundle bundle : item.getBundles()) {
            requests.add("/api/core/bundles/" + bundle.getID() + "/primaryBitstream");
            if (Constants.CONTENT_BUNDLE_NAME.equals(bundle.getName())) {
                List<Bitstream> files = bundle.getBitstreams();
                for (Bitstream file : files.subList(0, Math.min(SHOWN_FILES, files.size()))) {
                    requests.add(authorization(apiUrl() + "/core/bitstreams/" + file.getID(), "canDownload"));
                }
            }
        }
    }
}
