package com.shopsphere.bulkimportservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

@EnableDiscoveryClient
@SpringBootApplication
public class BulkImportServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(BulkImportServiceApplication.class, args);
    }
}
