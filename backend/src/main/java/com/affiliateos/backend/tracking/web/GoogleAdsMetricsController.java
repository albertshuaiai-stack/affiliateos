package com.affiliateos.backend.tracking.web;

import com.affiliateos.backend.tracking.application.GoogleAdsMetricsPushService;
import com.affiliateos.backend.tracking.application.MetricsPushResponse;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * ads_front Google Ads metrics push (4.6 §5.1 #4): Header X-AO-Integration-Token
 * (never in URL/logs); anonymous route permitted by SecurityConfiguration and
 * authenticated by the service; always no-store.
 */
@RestController
public class GoogleAdsMetricsController {

    private static final String TOKEN_HEADER = "X-AO-Integration-Token";

    private final GoogleAdsMetricsPushService service;

    public GoogleAdsMetricsController(GoogleAdsMetricsPushService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/integrations/google-ads/metrics")
    public ResponseEntity<MetricsPushResponse> push(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody(required = false) byte[] body
    ) {
        MetricsPushResponse response = service.push(token, body);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(response);
    }
}
