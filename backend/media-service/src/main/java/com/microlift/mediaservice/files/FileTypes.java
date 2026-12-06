package com.microlift.mediaservice.files;

import com.microlift.mediaservice.entity.StoredFile.Purpose;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Which kinds of file are accepted, and how a file is recognised. A file is what its first
 * bytes say it is: the name and the type the uploader states are never trusted on their own.
 */
public final class FileTypes {

    /** How many leading bytes {@link #recognise} needs. */
    public static final int HEAD_BYTES = 12;

    public static final String PNG = "image/png";
    public static final String JPEG = "image/jpeg";
    public static final String GIF = "image/gif";
    public static final String WEBP = "image/webp";
    public static final String PDF = "application/pdf";

    private static final Set<String> IMAGES = Set.of(PNG, JPEG, GIF, WEBP);
    private static final Map<String, String> EXTENSIONS = Map.of(PNG, "png", JPEG, "jpg", GIF, "gif", WEBP, "webp",
            PDF, "pdf");
    private static final long MEGABYTE = 1024L * 1024;

    private FileTypes() {
    }

    /** A campaign image is a picture. A document may also be a PDF. */
    public static boolean isAllowed(Purpose purpose, String contentType) {
        return IMAGES.contains(contentType) || (purpose != Purpose.CAMPAIGN_IMAGE && PDF.equals(contentType));
    }

    /** The largest file accepted: 5 MB for a picture on a campaign page, 10 MB for a document. */
    public static long maxBytes(Purpose purpose) {
        return (purpose == Purpose.CAMPAIGN_IMAGE ? 5 : 10) * MEGABYTE;
    }

    public static String extension(String contentType) {
        return EXTENSIONS.get(contentType);
    }

    /** What the first bytes of a file show it to be; empty if it is none of the accepted kinds. */
    public static Optional<String> recognise(byte[] head) {
        if (startsWith(head, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return Optional.of(PNG);
        }
        if (startsWith(head, 0, 0xFF, 0xD8, 0xFF)) {
            return Optional.of(JPEG);
        }
        if (startsWith(head, 0, 'G', 'I', 'F', '8') && head.length > 5 && (head[4] == '7' || head[4] == '9')
                && head[5] == 'a') {
            return Optional.of(GIF);
        }
        if (startsWith(head, 0, 'R', 'I', 'F', 'F') && startsWith(head, 8, 'W', 'E', 'B', 'P')) {
            return Optional.of(WEBP);
        }
        if (new String(head, StandardCharsets.ISO_8859_1).startsWith("%PDF-")) {
            return Optional.of(PDF);
        }
        return Optional.empty();
    }

    private static boolean startsWith(byte[] bytes, int offset, int... expected) {
        if (bytes.length < offset + expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if ((bytes[offset + i] & 0xFF) != expected[i]) {
                return false;
            }
        }
        return true;
    }
}
