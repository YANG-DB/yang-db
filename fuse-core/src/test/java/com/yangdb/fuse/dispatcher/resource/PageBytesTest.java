package com.yangdb.fuse.dispatcher.resource;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.yangdb.fuse.model.results.CsvQueryResult;
import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.OptionalLong;

/** A page's size in bytes of JSON, measured while serializing and never past the limit. */
public class PageBytesTest {
    private static final CsvQueryResult ROWS = new CsvQueryResult(new String[]{"a,b", "c,d", "ü,é"});

    private static long size() throws IOException {
        return new ObjectMapper().writeValueAsString(ROWS).getBytes(StandardCharsets.UTF_8).length;
    }

    @Test
    public void testMeasureIsTheUtf8SizeOfTheJson() throws IOException {
        Assert.assertEquals(OptionalLong.of(size()), PageBytes.measure(ROWS, size()));
        Assert.assertEquals(OptionalLong.of(0), PageBytes.measure(null, 0));
    }

    @Test
    public void testMeasureOverTheLimitIsEmpty() throws IOException {
        Assert.assertFalse(PageBytes.measure(ROWS, size() - 1).isPresent());
    }

    /** writes {@link #chunks} chunks of 1 KiB, counting them: a page of rows as large as needed, cheaply */
    @JsonSerialize(using = Endless.Writer.class)
    static final class Endless {
        final int chunks;
        int written;

        Endless(int chunks) {
            this.chunks = chunks;
        }

        static final class Writer extends JsonSerializer<Endless> {
            @Override
            public void serialize(Endless value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
                final String chunk = new String(new char[1024]).replace('\0', 'x');
                gen.writeStartArray();
                for (int i = 0; i < value.chunks; i++) {
                    value.written++;
                    gen.writeString(chunk);
                }
                gen.writeEndArray();
            }
        }
    }

    @Test
    public void testMeasureStopsSerializingSoonAfterTheLimit() {
        //100 MiB of rows, measured to 64 KiB: serializing stops within a buffer's worth past the limit
        Endless page = new Endless(100 * 1024);
        Assert.assertFalse(PageBytes.measure(page, 64 * 1024).isPresent());
        Assert.assertTrue("wrote " + page.written + " KiB", page.written < 64 + 64);
    }

    @Test
    public void testSerializeUnderTheLimitIsTheJson() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        Assert.assertArrayEquals(mapper.writeValueAsBytes(ROWS), PageBytes.serialize(mapper, ROWS, size()).get());
    }

    @Test
    public void testSerializeOverTheLimitIsEmptyAndStops() throws IOException {
        Endless page = new Endless(100 * 1024);
        Assert.assertFalse(PageBytes.serialize(new ObjectMapper(), page, 64 * 1024).isPresent());
        Assert.assertTrue("wrote " + page.written + " KiB", page.written < 64 + 64);
        Assert.assertFalse(PageBytes.serialize(new ObjectMapper(), ROWS, 0).isPresent());
    }

    @Test(expected = IOException.class)
    public void testSerializeFailureThatIsNotTheLimitIsThrown() throws IOException {
        PageBytes.serialize(new ObjectMapper(), new Object(), 1024);
    }

    @Test
    public void testMeasureOfRowsThatCantBeSerializedIsUnknown() {
        Assert.assertFalse(PageBytes.measure(new Object(), 1024).isPresent());
    }
}
