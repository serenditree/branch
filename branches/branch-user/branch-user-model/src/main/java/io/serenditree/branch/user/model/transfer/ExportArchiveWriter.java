package io.serenditree.branch.user.model.transfer;

import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.MessageBodyWriter;
import jakarta.ws.rs.ext.Provider;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

/**
 * Writes the bytes of an {@link ExportArchive}. The endpoint returns the archive itself rather than its bytes, because
 * the fence record interceptor takes the ID of the user from it.
 */
@Provider
@Produces(ExportArchive.MEDIA_TYPE)
public class ExportArchiveWriter implements MessageBodyWriter<ExportArchive> {

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        return ExportArchive.class.isAssignableFrom(type);
    }

    @Override
    public void writeTo(
        ExportArchive archive,
        Class<?> type,
        Type genericType,
        Annotation[] annotations,
        MediaType mediaType,
        MultivaluedMap<String, Object> httpHeaders,
        OutputStream entityStream
    ) throws IOException {
        entityStream.write(archive.content());
    }
}
