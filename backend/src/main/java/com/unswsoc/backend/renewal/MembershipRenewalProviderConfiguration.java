package com.unswsoc.backend.renewal;

import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MembershipRenewalProperties.class)
public class MembershipRenewalProviderConfiguration {
    @Bean
    MembershipRenewalProvider membershipRenewalProvider(MembershipRenewalProperties properties, Clock clock,
            StringRedisTemplate redis, @Value("${unswsoc.vc.redis-namespace:unswsoc:vc}") String namespace) {
        return switch (properties.mode()) {
            case "disabled" -> new DisabledMembershipRenewalProvider(properties);
            case "simulated" -> new SimulatedMembershipRenewalProvider(properties, redis, namespace, clock);
            case "credworks" -> new CredWorksMembershipRenewalProvider(properties, clock);
            default -> throw new IllegalStateException("Unsupported membership renewal mode");
        };
    }
}
