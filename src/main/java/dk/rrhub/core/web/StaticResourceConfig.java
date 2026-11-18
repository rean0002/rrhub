package dk.rrhub.core.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.AbstractResourceResolver;
import org.springframework.web.servlet.resource.ResourceResolverChain;

import java.time.Duration;
import java.util.List;

/**
 * Hvor længe browseren må gemme de statiske filer. Spring Security sætter "no-store" på alle svar, der ikke selv har
 * et Cache-Control-header, så /api får stadig "no-store".
 *
 * - CSS og JS hentes fra /v/&lt;byggets version&gt;/css/... og /v/&lt;version&gt;/js/... (sidernes adresser får
 *   versionen af Maven, se pom.xml). En ny deploy giver nye adresser, så filerne må gemmes i et år ("immutable"),
 *   og en side får altid CSS og JS fra samme deploy som sig selv. Relative imports i JS-modulerne arver versionen.
 * - En anden version end den nuværende (en side fra før en deploy) får de nuværende filer, men uden lang cache.
 * - Fonte og ikoner: 30 dage. Skiftes en font eller et ikon, skal filen have et nyt navn.
 * - Alt andet (sider, manifest): "no-cache" via spring.web.resources.cache.cachecontrol.no-cache i
 *   application.properties. Browseren genbruger filen, når serveren svarer 304 (Last-Modified).
 * - sw.js: "no-cache", se PwaWebConfig.
 */
@Configuration
public class StaticResourceConfig implements WebMvcConfigurer {

    static final CacheControl VERSIONED = CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable();
    static final CacheControl LONG = CacheControl.maxAge(Duration.ofDays(30)).cachePublic();

    private final String buildVersion;

    public StaticResourceConfig(@Value("${rrhub.build-version}") String buildVersion) {
        if (buildVersion.isBlank() || buildVersion.contains("/")) {
            throw new IllegalStateException("rrhub.build-version skal være en version uden skråstreg");
        }
        this.buildVersion = buildVersion;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String current = "/v/" + buildVersion;
        registry.addResourceHandler(current + "/css/**")
                .addResourceLocations("classpath:/static/css/")
                .setCacheControl(VERSIONED);
        registry.addResourceHandler(current + "/js/**")
                .addResourceLocations("classpath:/static/js/")
                .setCacheControl(VERSIONED);
        // Mindre præcis end ovenfor, så den bruges kun til andre versioner
        registry.addResourceHandler("/v/*/css/**", "/v/*/js/**")
                .addResourceLocations("classpath:/static/")
                .setCacheControl(CacheControl.noCache())
                .resourceChain(false)
                .addResolver(new WithoutVersionResolver());
        registry.addResourceHandler("/fonts/**")
                .addResourceLocations("classpath:/static/fonts/")
                .setCacheControl(LONG);
        registry.addResourceHandler("/icons/**")
                .addResourceLocations("classpath:/static/icons/")
                .setCacheControl(LONG);
    }

    /**
     * "20261101120000/css/app.css" (stien efter /v/) bliver til "css/app.css". Kun css/ og js/; alt andet giver
     * ingen fil, også hvis handlerens mønstre skulle blive bredere.
     */
    static final class WithoutVersionResolver extends AbstractResourceResolver {

        @Override
        protected Resource resolveResourceInternal(HttpServletRequest request, String requestPath,
                                                   List<? extends Resource> locations, ResourceResolverChain chain) {
            int slash = requestPath.indexOf('/');
            if (slash < 0) return null;
            String path = requestPath.substring(slash + 1);
            if (!path.startsWith("css/") && !path.startsWith("js/")) return null;
            return chain.resolveResource(request, path, locations);
        }

        @Override
        protected String resolveUrlPathInternal(String resourceUrlPath, List<? extends Resource> locations,
                                                ResourceResolverChain chain) {
            return null;
        }
    }
}
