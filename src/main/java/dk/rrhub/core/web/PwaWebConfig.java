package dk.rrhub.core.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.config.annotation.ContentNegotiationConfigurer;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * PWA-filerne (trin 12) fra src/main/resources/static.
 *
 * - manifest.webmanifest sendes som application/manifest+json. Hverken Tomcat eller Spring kender endelsen.
 * - sw.js sendes med "Cache-Control: no-cache", så browseren altid spørger serveren, om der er en ny service worker.
 *   (Spring Security sætter ellers "no-store" på alle filer, se SecurityConfig. Den lader et header, der allerede
 *   er sat, være.) De andre statiske filers cache står i StaticResourceConfig.
 */
@Configuration
public class PwaWebConfig implements WebMvcConfigurer {

    static final MediaType MANIFEST = MediaType.valueOf("application/manifest+json");

    @Override
    public void configureContentNegotiation(ContentNegotiationConfigurer configurer) {
        configurer.mediaType("webmanifest", MANIFEST);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/sw.js")
                .addResourceLocations("classpath:/static/")
                .setCacheControl(CacheControl.noCache());
    }
}
