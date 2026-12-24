package com.claimsaathi.shared;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Duration;
import java.util.List;

/** Serves the website, which the Docker build puts in the static folder. */
@Configuration
class WebsiteRoutes implements WebMvcConfigurer {
    /** The website shows its own page for these addresses, so opening or reloading them must work. */
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        for (String page : List.of("/sign-in", "/claims", "/cases/{id}", "/cases/{id}/letter", "/cases/{id}/policy")) {
            registry.addViewController(page).setViewName("forward:/index.html");
        }
    }

    /** These file names change whenever their content does. */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/**").addResourceLocations("classpath:/static/assets/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
    }
}
