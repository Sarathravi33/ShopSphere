package com.shopsphere.orderservice.config;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * The first {@code @LoadBalanced} client in this project — every earlier service only
 * ever received calls (via the gateway), none called another service directly. This
 * resolves URIs like {@code http://catalog-service/...} through Eureka + Spring Cloud
 * LoadBalancer instead of a hardcoded host:port.
 */
@Configuration
public class RestClientConfig {

    @Bean
    @LoadBalanced
    public RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }
}
