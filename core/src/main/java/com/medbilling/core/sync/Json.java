package com.medbilling.core.sync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.function.Function;

/** The one JSON setup counters share: dates and months travel as ISO text. */
public final class Json {
    private static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .registerTypeAdapter(LocalDate.class, text(LocalDate::toString, LocalDate::parse))
            .registerTypeAdapter(LocalDateTime.class,
                    text(DateTimeFormatter.ISO_LOCAL_DATE_TIME::format, LocalDateTime::parse))
            .registerTypeAdapter(YearMonth.class, text(YearMonth::toString, YearMonth::parse))
            .create();

    private Json() {
    }

    public static Gson gson() {
        return GSON;
    }

    private static <T> TypeAdapter<T> text(Function<T, String> write, Function<String, T> read) {
        return new TypeAdapter<T>() {
            @Override
            public void write(JsonWriter out, T value) throws IOException {
                out.value(write.apply(value));
            }

            @Override
            public T read(JsonReader in) throws IOException {
                return read.apply(in.nextString());
            }
        }.nullSafe();
    }
}
