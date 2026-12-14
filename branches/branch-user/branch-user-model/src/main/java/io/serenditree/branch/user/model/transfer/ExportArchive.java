package io.serenditree.branch.user.model.transfer;

import io.serenditree.fence.model.api.FenceEntity;
import io.serenditree.root.util.maple.Maple;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Zip archive with everything Serenditree stores about a user (GDPR Art. 15, 20). It is a {@link FenceEntity} with the
 * ID of the user, so that the fence record of its creation limits how often a user can create one.
 *
 * @param id       ID of the user.
 * @param filename Suggested name of the file.
 * @param content  Bytes of the zip archive.
 */
public record ExportArchive(Long id, String filename, byte[] content) implements FenceEntity<Long> {

    public static final String MEDIA_TYPE = "application/zip";

    @Override
    public Long getId() {
        return this.id;
    }

    /**
     * Keeps the content out of the logs.
     *
     * @return JSON-formatted ID, filename and size.
     */
    @Override
    public String toString() {
        final Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", this.id);
        fields.put("filename", this.filename);
        fields.put("bytes", this.content == null ? 0 : this.content.length);

        return Maple.json(fields);
    }
}
