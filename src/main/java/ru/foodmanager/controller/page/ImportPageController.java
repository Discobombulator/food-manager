package ru.foodmanager.controller.page;

import jakarta.servlet.MultipartConfigElement;
import org.springframework.boot.web.servlet.MultipartConfigFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.importer.CatalogParser;
import ru.foodmanager.service.CatalogImportService;

@Controller
public class ImportPageController {
    private final CatalogImportService importer;

    public ImportPageController(CatalogImportService importer) {
        this.importer = importer;
    }

    @GetMapping("/admin/catalog/import")
    String page() {
        return "admin/import";
    }

    @PostMapping(path = "/admin/catalog/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseBody
    ResponseEntity<CatalogImportService.Report> submit(@RequestParam MultipartFile catalog,
                                                       @RequestParam(defaultValue = "true") boolean dryRun,
                                                       @RequestParam(defaultValue = "false") boolean allowDemo) throws Exception {
        if (catalog.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "CATALOG_FILE_REQUIRED", "Выберите JSON-файл каталога.");
        if (catalog.getSize() > CatalogParser.MAX_FILE_BYTES)
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "REQUEST_TOO_LARGE", "Размер файла превышает 5 МБ.");
        var report = importer.run(catalog.getBytes(), dryRun, allowDemo);
        return ResponseEntity.status(report.valid() ? HttpStatus.OK : HttpStatus.UNPROCESSABLE_ENTITY).body(report);
    }

    @Bean
    static MultipartConfigElement catalogMultipartConfig() {
        var factory = new MultipartConfigFactory();
        factory.setMaxFileSize(DataSize.ofBytes(CatalogParser.MAX_FILE_BYTES));
        factory.setMaxRequestSize(DataSize.ofBytes(CatalogParser.MAX_FILE_BYTES + 16_384));
        return factory.createMultipartConfig();
    }
}
