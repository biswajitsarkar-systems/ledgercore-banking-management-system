package io.github.biswajitsarkarsystems.ledgercore.common.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OpenApiDocsController {

    private static final String SWAGGER_UI_VERSION = "5.18.2";
    private static final MediaType APPLICATION_YAML = MediaType.parseMediaType("application/yaml");

    @GetMapping(value = "/v3/api-docs.yaml", produces = "application/yaml")
    public ResponseEntity<String> openApiYaml() throws IOException {
        ClassPathResource resource = new ClassPathResource("openapi/openapi.yaml");
        String yaml = resource.getContentAsString(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(APPLICATION_YAML)
                .body(yaml);
    }

    @GetMapping(value = "/swagger-ui.html", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> swaggerUi() {
        String html = """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <title>LedgerCore API — Swagger UI</title>
                  <link rel="stylesheet" href="/webjars/swagger-ui/%s/swagger-ui.css" />
                  <style>
                    html, body { margin: 0; padding: 0; background: #fafafa; }
                  </style>
                </head>
                <body>
                  <div id="swagger-ui"></div>
                  <script src="/webjars/swagger-ui/%s/swagger-ui-bundle.js"></script>
                  <script>
                    window.onload = function () {
                      window.ui = SwaggerUIBundle({
                        url: "/v3/api-docs.yaml",
                        dom_id: "#swagger-ui",
                        deepLinking: true,
                        persistAuthorization: true
                      });
                    };
                  </script>
                </body>
                </html>
                """.formatted(SWAGGER_UI_VERSION, SWAGGER_UI_VERSION);

        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .body(html);
    }
}