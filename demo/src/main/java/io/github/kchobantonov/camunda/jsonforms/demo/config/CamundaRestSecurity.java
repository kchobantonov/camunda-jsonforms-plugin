package io.github.kchobantonov.camunda.jsonforms.demo.config;

import java.util.List;
import org.camunda.bpm.engine.ProcessEngine;
import org.camunda.bpm.engine.rest.security.auth.ProcessEngineAuthenticationFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.util.UrlPathHelper;

/**
 * Demo HTTP security configuration for authenticated REST and explicitly public workflow routes.
 */
@Configuration
public class CamundaRestSecurity {

    @Bean
    public FilterRegistrationBean<CorsFilter> corsFilter() {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        config.setAllowedOrigins(
                List.of("http://localhost:5173")); // pnpm run camunda-wc:dev frontend origin
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        source.registerCorsConfiguration("/engine-rest/**", config);
        source.registerCorsConfiguration("/forms/**", config);
        UrlPathHelper urlPathHelper = new UrlPathHelper();
        urlPathHelper.setAlwaysUseFullPath(true);
        source.setUrlPathHelper(urlPathHelper);

        FilterRegistrationBean<CorsFilter> bean =
                new FilterRegistrationBean<>(new CorsFilter(source));
        bean.setOrder(0); // make sure this runs **before** authentication filter
        return bean;
    }

    // The native filter installs/clears identities; the provider adds the restricted demo guest.
    @Bean
    public FilterRegistrationBean<ProcessEngineAuthenticationFilter>
            processEngineAuthenticationFilter() {
        FilterRegistrationBean<ProcessEngineAuthenticationFilter> registration =
                new FilterRegistrationBean<>();
        registration.setName("camunda-auth");
        registration.setOrder(10);
        registration.setFilter(new ProcessEngineAuthenticationFilter());
        registration.addInitParameter(
                "authentication-provider", WorkflowAuthenticationProvider.class.getName());
        registration.addUrlPatterns("/engine-rest/*");
        return registration;
    }

    @Bean
    public FilterRegistrationBean<AnonymousWorkflowRestFilter> anonymousWorkflowRestFilter(
            ProcessEngine engine) {
        var registration = new FilterRegistrationBean<>(new AnonymousWorkflowRestFilter(engine));
        registration.setName("anonymous-workflow-surface");
        registration.setOrder(20); // after the native filter installs the request identity
        registration.addUrlPatterns("/engine-rest/*");
        return registration;
    }
}
