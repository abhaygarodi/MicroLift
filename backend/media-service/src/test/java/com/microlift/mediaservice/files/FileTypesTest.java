package com.microlift.mediaservice.files;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.mediaservice.entity.StoredFile.Purpose;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** A file is what its first bytes say it is. */
class FileTypesTest {

    @Test
    void eachAcceptedKindIsRecognisedByItsFirstBytes() {
        assertThat(FileTypes.recognise(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0}))
                .contains(FileTypes.PNG);
        assertThat(FileTypes.recognise(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10}))
                .contains(FileTypes.JPEG);
        assertThat(FileTypes.recognise("GIF89a......".getBytes(StandardCharsets.US_ASCII))).contains(FileTypes.GIF);
        assertThat(FileTypes.recognise("GIF87a......".getBytes(StandardCharsets.US_ASCII))).contains(FileTypes.GIF);
        assertThat(FileTypes.recognise("RIFF\u0010\u0000\u0000\u0000WEBP".getBytes(StandardCharsets.ISO_8859_1)))
                .contains(FileTypes.WEBP);
        assertThat(FileTypes.recognise("%PDF-1.7\n%...".getBytes(StandardCharsets.US_ASCII))).contains(FileTypes.PDF);
    }

    @Test
    void anythingElseIsNotRecognisedWhateverItIsCalled() {
        assertThat(FileTypes.recognise("MZ\u0090\u0000 a program".getBytes(StandardCharsets.ISO_8859_1))).isEmpty();
        assertThat(FileTypes.recognise("<html><script>".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(FileTypes.recognise("<svg xmlns=".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(FileTypes.recognise("RIFF\u0010\u0000\u0000\u0000WAVE".getBytes(StandardCharsets.ISO_8859_1))).isEmpty();
        assertThat(FileTypes.recognise("GIF80a".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        // Too short to tell, or empty.
        assertThat(FileTypes.recognise(new byte[] {(byte) 0x89, 'P', 'N', 'G'})).isEmpty();
        assertThat(FileTypes.recognise(new byte[0])).isEmpty();
    }

    @Test
    void aCampaignImageIsAPictureAndADocumentMayAlsoBeAPdf() {
        assertThat(FileTypes.isAllowed(Purpose.CAMPAIGN_IMAGE, FileTypes.JPEG)).isTrue();
        assertThat(FileTypes.isAllowed(Purpose.CAMPAIGN_IMAGE, FileTypes.PDF)).isFalse();
        assertThat(FileTypes.isAllowed(Purpose.KYC_DOCUMENT, FileTypes.PDF)).isTrue();
        assertThat(FileTypes.isAllowed(Purpose.CAMPAIGN_DOCUMENT, FileTypes.PNG)).isTrue();
        assertThat(FileTypes.isAllowed(Purpose.KYC_DOCUMENT, "image/svg+xml")).isFalse();
        assertThat(FileTypes.isAllowed(Purpose.KYC_DOCUMENT, "text/html")).isFalse();
    }

    @Test
    void picturesMayBeFiveMegabytesAndDocumentsTen() {
        assertThat(FileTypes.maxBytes(Purpose.CAMPAIGN_IMAGE)).isEqualTo(5L * 1024 * 1024);
        assertThat(FileTypes.maxBytes(Purpose.KYC_DOCUMENT)).isEqualTo(10L * 1024 * 1024);
        assertThat(FileTypes.maxBytes(Purpose.CAMPAIGN_DOCUMENT)).isEqualTo(10L * 1024 * 1024);
    }
}
