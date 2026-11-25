package ru.foodmanager.bootstrap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import ru.foodmanager.importer.CatalogParser;
import ru.foodmanager.service.CatalogImportService;

@Component
public class CatalogStartup implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(CatalogStartup.class);
    private final CatalogImportService importer;
    private final ResourceLoader resources;
    @Value("${catalog.demo-enabled:false}")
    boolean demo;
    @Value("${catalog.import-path:}")
    String path;
    @Value("${catalog.dry-run:true}")
    boolean dryRun;
    @Value("${catalog.builtin-path:classpath:catalog/reference-current.json}")
    String builtinPath;

    public CatalogStartup(CatalogImportService importer, ResourceLoader resources) {
        this.importer = importer;
        this.resources = resources;
    }

    public void run(ApplicationArguments args) throws Exception {
        if (!path.isBlank()) {
            try (var stream = resources.getResource("file:" + path).getInputStream()) {
                var report = importer.run(stream.readNBytes(5_000_001), dryRun, demo);
                log.info("Catalog import report: {}", report);
                if (!report.valid())
                    throw new IllegalArgumentException("Catalog validation failed: " + report.errors());
            }
        } else if (demo) {
            try (var stream = resources.getResource(builtinPath).getInputStream()) {
                var seed = importer.seedIfEmpty(stream.readNBytes(CatalogParser.MAX_FILE_BYTES + 1));
                if (seed.isEmpty()) {
                    log.info("Existing catalog retained");
                    return;
                }
                var report = seed.get();
                if (!report.valid()) throw new IllegalStateException("Invalid demo fixture: " + report.errors());
                log.info("Demonstration catalog available ({} dishes); not verified nutrition or allergen data", report.dishCount());
            }
        }
    }
}
