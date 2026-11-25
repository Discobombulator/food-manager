package ru.foodmanager.importer;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import ru.foodmanager.dto.CatalogDocument;

import java.io.IOException;

@Component
public class CatalogParser {
    public static final int MAX_FILE_BYTES = 5_000_000;

    private final ObjectMapper json;

    public CatalogParser(ObjectMapper json) {
        this.json = json;
    }

    public CatalogDocument parse(byte[] bytes) throws IOException {
        if (bytes.length > MAX_FILE_BYTES) throw new IllegalArgumentException("Catalog file exceeds 5 MB");
        return json.readValue(bytes, CatalogDocument.class);
    }

    public byte[] serializeRecipe(CatalogDocument.Dish recipe) throws IOException {
        return json.writeValueAsBytes(recipe);
    }
}
