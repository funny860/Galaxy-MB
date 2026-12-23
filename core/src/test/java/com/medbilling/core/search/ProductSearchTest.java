package com.medbilling.core.search;

import static com.medbilling.core.TestData.product;
import static org.assertj.core.api.Assertions.assertThat;

import com.medbilling.core.catalog.Product;
import com.medbilling.core.catalog.Schedule;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProductSearchTest {
    private final Product dolo = product("DOLO 650 TAB", "Paracetamol");
    private final Product dolonex = product("DOLONEX DT TAB", "Piroxicam");
    private final Product calpol = product("CALPOL 500 TAB", "Paracetamol");
    private final Product azithral = product("AZITHRAL 500 TAB", "Azithromycin");
    private final Product azee = product("AZEE 500 TAB", "Azithromycin");
    private final ProductSearch search = new ProductSearch(List.of(dolo, dolonex, calpol, azithral, azee));

    @Test
    void prefixesOfNamesComeFirst() {
        assertThat(search.search("dolo", 20)).containsExactly(dolo, dolonex);
        assertThat(search.search("azi 500", 20)).containsExactly(azithral, azee);
    }

    @Test
    void misspelledGenericNamesStillMatch() {
        assertThat(search.search("paracetmol", 20)).containsExactly(calpol, dolo);
    }

    @Test
    void nothingMatchesNonsenseOrBlank() {
        assertThat(search.search("xyz", 20)).isEmpty();
        assertThat(search.search("  ", 20)).isEmpty();
    }

    @Test
    void upsertReplacesById() {
        var renamed = new Product(dolo.id(), "DOLO 500 TAB", "Paracetamol", "", "", 500, 10, "TAB", Schedule.NONE, 0);
        search.upsert(renamed);
        assertThat(search.search("dolo 500", 20)).containsExactly(renamed);
    }

    @Test
    void resultsAreCutToTheLimit() {
        assertThat(search.search("tab", 2)).hasSize(2);
    }
}
