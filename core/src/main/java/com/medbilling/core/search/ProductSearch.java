package com.medbilling.core.search;

import com.medbilling.core.catalog.Names;
import com.medbilling.core.catalog.Product;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** In-memory item search by name or generic name, forgiving small misspellings. */
public final class ProductSearch {
    private record Entry(Product product, List<String> nameWords, List<String> genericWords) {
    }

    private record Hit(Product product, int score) {
    }

    private final Map<UUID, Entry> entries = new LinkedHashMap<>();

    public ProductSearch(Collection<Product> products) {
        products.forEach(this::upsert);
    }

    /** Adds the item, or replaces the one with the same id. */
    public synchronized void upsert(Product product) {
        entries.put(product.id(), new Entry(product, words(product.name()), words(product.genericName())));
    }

    /** Best matches first; every query word must match a word of the name or generic name. */
    public synchronized List<Product> search(String query, int limit) {
        List<String> queryWords = words(query);
        if (queryWords.isEmpty()) {
            return List.of();
        }
        List<Hit> hits = new ArrayList<>();
        for (Entry e : entries.values()) {
            int total = 0;
            boolean all = true;
            for (String q : queryWords) {
                int s = score(q, e);
                if (s == 0) {
                    all = false;
                    break;
                }
                total += s;
            }
            if (!all) {
                continue;
            }
            if (!e.nameWords().isEmpty() && e.nameWords().get(0).startsWith(queryWords.get(0))) {
                total += 5;
            }
            hits.add(new Hit(e.product(), total));
        }
        return hits.stream()
                .sorted(Comparator.comparingInt(Hit::score).reversed()
                        .thenComparing(h -> h.product().name()))
                .limit(limit)
                .map(Hit::product)
                .toList();
    }

    private static int score(String q, Entry e) {
        int best = 0;
        for (String w : e.nameWords()) {
            if (w.startsWith(q)) {
                return 3;
            }
        }
        for (String w : e.genericWords()) {
            if (w.startsWith(q)) {
                best = 2;
            }
        }
        if (best == 0 && q.length() >= 4) {
            for (String w : concat(e.nameWords(), e.genericWords())) {
                if (fuzzy(q, w)) {
                    return 1;
                }
            }
        }
        return best;
    }

    private static boolean fuzzy(String q, String word) {
        int allowed = q.length() >= 7 ? 2 : 1;
        if (Fuzzy.distance(q, word) <= allowed) {
            return true;
        }
        return word.length() > q.length() && Fuzzy.distance(q, word.substring(0, q.length())) <= allowed;
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }

    private static List<String> words(String text) {
        String n = Names.normalize(text);
        return n.isEmpty() ? List.of() : List.of(n.split(" "));
    }
}
