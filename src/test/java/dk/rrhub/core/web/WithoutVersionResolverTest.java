package dk.rrhub.core.web;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.resource.PathResourceResolver;
import org.springframework.web.servlet.resource.ResourceResolverChain;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Stien efter /v/ uden versionen: kun CSS og JS fra static/. */
class WithoutVersionResolverTest {

    private final StaticResourceConfig.WithoutVersionResolver resolver = new StaticResourceConfig.WithoutVersionResolver();
    private final List<Resource> locations = List.of(new ClassPathResource("static/"));
    private final HttpServletRequest request = new MockHttpServletRequest();

    /** Kæden efter resolveren: Springs almindelige opslag i locations. */
    private final ResourceResolverChain chain = new ResourceResolverChain() {
        private final PathResourceResolver path = new PathResourceResolver();

        @Override
        public Resource resolveResource(HttpServletRequest req, String requestPath, List<? extends Resource> locs) {
            return path.resolveResource(req, requestPath, locs, this);
        }

        @Override
        public String resolveUrlPath(String resourcePath, List<? extends Resource> locs) {
            return null;
        }
    };

    private Resource resolve(String path) {
        return resolver.resolveResource(request, path, locations, chain);
    }

    @Test
    void cssOgJsFindesUdenVersionen() throws Exception {
        assertThat(resolve("20200101000000/css/app.css").getFilename()).isEqualTo("app.css");
        assertThat(resolve("gammel/js/clerk.js").getFilename()).isEqualTo("clerk.js");
    }

    @Test
    void andetEndCssOgJsGiverIngenFil() {
        assertThat(resolve("20200101000000/login.html")).isNull();
        assertThat(resolve("20200101000000/fonts/newsreader-latin.woff2")).isNull();
        assertThat(resolve("20200101000000/application.properties")).isNull();
        assertThat(resolve("uden-skråstreg")).isNull();
        assertThat(resolve("20200101000000/js/findes-ikke.js")).isNull();
    }
}
