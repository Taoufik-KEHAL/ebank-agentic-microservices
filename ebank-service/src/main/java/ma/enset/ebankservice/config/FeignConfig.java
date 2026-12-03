package ma.enset.ebankservice.config;

import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Configuration;

/**
 * Active les clients OpenFeign du package client.
 *
 * @author Taoufik KEHAL
 */
@Configuration
@EnableFeignClients(basePackages = "ma.enset.ebankservice.client")
public class FeignConfig {
}