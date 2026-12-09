package com.microlift.mediaservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.security.TestTokens;
import com.microlift.mediaservice.support.IntegrationTestBase;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Who may call what in the media service. Each endpoint is called as nobody, as the owner
 * of the file, as another signed-in user and as an administrator.
 */
class AccessRulesIT extends IntegrationTestBase {

    @Test
    void everyEndpointAnswersEachKindOfCallerAsDesigned() {
        long ownerId = newUserId();
        String owner = user(ownerId);
        Map<String, String> callers = new LinkedHashMap<>();
        callers.put("anonymous", null);
        callers.put("owner", owner);
        callers.put("other user", user(newUserId()));
        callers.put("admin", ADMIN);
        Object image = uploaded("CAMPAIGN_IMAGE", PNG, png(600), owner).get("id");
        Object document = uploaded("KYC_DOCUMENT", PDF, pdf(600), owner).get("id");
        Map<String, Object> waiting = announce("KYC_DOCUMENT", PDF, 600, owner).getBody();
        send(waiting, pdf(600), PDF);
        SoftAssertions rules = new SoftAssertions();

        //                                                                       anonymous owner other-user admin
        expect(rules, callers, "POST /api/v1/media/uploads",
                c -> announce("CAMPAIGN_IMAGE", PNG, 600, c).getStatusCode().value(), 401, 201, 201, 201);
        expect(rules, callers, "POST /api/v1/media/upload (removed)",
                c -> uploadInOneRequest(png(600), "a.png", null, c).getStatusCode().value(), 401, 404, 404, 404);
        expect(rules, callers, "GET  /api/v1/media/files/{public image}",
                c -> fetchAs(c, "/api/v1/media/files/" + image), 302, 302, 302, 302);
        expect(rules, callers, "GET  /api/v1/media/files/{private document}",
                c -> fetchAs(c, "/api/v1/media/files/" + document), 404, 404, 404, 404);
        expect(rules, callers, "GET  /api/v1/media/documents/{private document}",
                c -> get("/api/v1/media/documents/" + document, c).getStatusCode().value(), 401, 200, 404, 200);
        expect(rules, callers, "GET  /api/v1/media/documents/{public image}",
                c -> get("/api/v1/media/documents/" + image, c).getStatusCode().value(), 401, 404, 404, 404);
        expect(rules, callers, "GET  /api/v1/media/documents/{id}/access-log",
                c -> getList("/api/v1/media/documents/" + document + "/access-log", c).getStatusCode().value(),
                401, 403, 403, 200);
        expect(rules, callers, "GET  /internal/media/files/{id}",
                c -> get("/internal/media/files/" + document, c).getStatusCode().value(), 401, 200, 404, 200);
        // Only the uploader finishes an upload; not even an administrator does it for them.
        expect(rules, callers, "POST /api/v1/media/uploads/{id}/complete",
                c -> complete(waiting.get("fileId"), c).getStatusCode().value(), 401, 200, 404, 404);

        rules.assertAll();
    }

    @Test
    void tokensThatAreExpiredForgedOrFromAnotherIssuerAreRefused() {
        Object document = uploaded("KYC_DOCUMENT", PDF, pdf(600), user(77)).get("id");

        for (String bad : List.of(TestTokens.expiredToken(77, "BENEFICIARY"), TestTokens.forgedToken(1, "ADMIN"),
                TestTokens.tokenFromAnotherIssuer(1, "ADMIN"), "not-a-token")) {
            assertThat(get("/api/v1/media/documents/" + document, bad).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(announce("CAMPAIGN_IMAGE", PNG, 600, bad).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
    }

    private interface Call {
        int as(String token);
    }

    /** A GET with an optional token that does not follow the redirect. */
    private int fetchAs(String token, String path) {
        return http.get().uri(path).headers(headers -> {
            if (token != null) {
                headers.setBearerAuth(token);
            }
        }).retrieve().toBodilessEntity().getStatusCode().value();
    }

    private static void expect(SoftAssertions rules, Map<String, String> callers, String endpoint, Call call,
            int... expected) {
        int index = 0;
        for (Map.Entry<String, String> caller : callers.entrySet()) {
            rules.assertThat(call.as(caller.getValue())).as("%s as %s", endpoint, caller.getKey())
                    .isEqualTo(expected[index++]);
        }
    }
}
