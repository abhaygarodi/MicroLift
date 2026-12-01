package com.microlift.donationservice.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Starts the whole service on a random port against an empty MySQL 8.4 container, with the
 * campaign service replaced by {@link CampaignServiceStub}. Every subclass shares one
 * application and one database, so tests must use their own data.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(MySqlContainerConfig.class)
public abstract class IntegrationTestBase {

    protected static final CampaignServiceStub CAMPAIGN_SERVICE = CampaignServiceStub.start();

    @DynamicPropertySource
    static void campaignServiceAddress(DynamicPropertyRegistry registry) {
        registry.add("microlift.services.campaign.url", CAMPAIGN_SERVICE::baseUrl);
    }
}
