package com.microlift.common.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.microlift.common.security.TestTokens;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

class MediaFilesTest {

    private static final MediaServiceStub MEDIA_SERVICE = MediaServiceStub.start();
    private static final long OWNER = 42;
    private static final String WHAT = "The KYC document";

    private final MediaFiles files = new MediaFiles(RestClient.builder(), MEDIA_SERVICE.url(),
            Duration.ofSeconds(2), Duration.ofSeconds(5));

    @BeforeEach
    void signedInAsTheOwner() {
        MEDIA_SERVICE.reset();
        signIn(TestTokens.token(OWNER, "BENEFICIARY"));
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @AfterAll
    static void stop() {
        MEDIA_SERVICE.stop();
    }

    @Test
    void aFinishedFileOfTheRightKindIsAcceptedAndItsOwnAddressIsReturned() {
        String address = MEDIA_SERVICE.file(MediaFiles.KYC_DOCUMENT, OWNER);
        String fileId = address.substring(address.lastIndexOf('/') + 1);

        MediaFiles.UploadedFile byAddress = files.require(address, MediaFiles.KYC_DOCUMENT, WHAT, OWNER);
        MediaFiles.UploadedFile byIdAlone = files.require(fileId, MediaFiles.KYC_DOCUMENT, WHAT, OWNER);
        MediaFiles.UploadedFile byAnotherHost = files.require("https://elsewhere.example/x/" + fileId + ".pdf",
                MediaFiles.KYC_DOCUMENT, WHAT, OWNER);

        assertThat(byAddress.url()).isEqualTo(address);
        assertThat(byAddress.ownerId()).isEqualTo(OWNER);
        // Whatever the client wrote in front of the ID, the address kept is the media service's own.
        assertThat(byIdAlone.url()).isEqualTo(address);
        assertThat(byAnotherHost.url()).isEqualTo(address);
    }

    @Test
    void theQuestionIsAskedWithTheCallersOwnToken() {
        String token = TestTokens.token(OWNER, "BENEFICIARY");
        signIn(token);

        files.require(MEDIA_SERVICE.file(MediaFiles.KYC_DOCUMENT, OWNER), MediaFiles.KYC_DOCUMENT, WHAT, OWNER);

        assertThat(MEDIA_SERVICE.calls()).singleElement()
                .satisfies(call -> assertThat(call.authorization()).isEqualTo("Bearer " + token));
    }

    @Test
    void anAddressThatIsNotAFileOfOursIsRefusedWithoutAsking() {
        for (String address : new String[] {null, "", "http://localhost/files/id.pdf", "../../etc/passwd",
            "https://api.microlift.example/api/v1/media/documents/not-an-id"}) {
            assertThatThrownBy(() -> files.require(address, MediaFiles.KYC_DOCUMENT, WHAT, OWNER))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("The KYC document must be a file uploaded to MicroLift.");
        }
        assertThat(MEDIA_SERVICE.calls()).isEmpty();
    }

    @Test
    void aFileThatDoesNotExistOrBelongsToSomeoneElseIsRefusedTheSameWay() {
        String someoneElses = MEDIA_SERVICE.file(MediaFiles.KYC_DOCUMENT, 7);

        assertThatThrownBy(() -> files.require(MEDIA_SERVICE.missingFile(), MediaFiles.KYC_DOCUMENT, WHAT, OWNER))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("The KYC document was not found. Upload it again.");
        assertThatThrownBy(() -> files.require(someoneElses, MediaFiles.KYC_DOCUMENT, WHAT, OWNER))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("The KYC document was not found. Upload it again.");
    }

    @Test
    void anAdministratorCannotAttachAFileThatBelongsToAThirdUser() {
        String someoneElses = MEDIA_SERVICE.file(MediaFiles.KYC_DOCUMENT, 7);
        signIn(TestTokens.token(1, "ADMIN"));

        // The media service answers an administrator about any file; the uploader is still checked here.
        assertThatThrownBy(() -> files.require(someoneElses, MediaFiles.KYC_DOCUMENT, WHAT, OWNER, 1L))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("The KYC document was not found. Upload it again.");
        assertThat(files.require(someoneElses, MediaFiles.KYC_DOCUMENT, WHAT, 7L, 1L).ownerId()).isEqualTo(7);
    }

    @Test
    void aFileOfAnotherKindOrOneStillUploadingIsRefused() {
        String picture = MEDIA_SERVICE.file(MediaFiles.CAMPAIGN_IMAGE, OWNER);
        String unfinished = MEDIA_SERVICE.unfinishedFile(MediaFiles.KYC_DOCUMENT, OWNER);

        assertThatThrownBy(() -> files.require(picture, MediaFiles.KYC_DOCUMENT, WHAT, OWNER))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("uploaded as something else");
        assertThatThrownBy(() -> files.require(unfinished, MediaFiles.KYC_DOCUMENT, WHAT, OWNER))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("has not finished uploading");
    }

    @Test
    void whenTheMediaServiceIsDownTheCallerIsToldToTryLaterAndNothingIsAccepted() {
        String address = MEDIA_SERVICE.file(MediaFiles.KYC_DOCUMENT, OWNER);
        MEDIA_SERVICE.unavailable(true);

        assertThatThrownBy(() -> files.require(address, MediaFiles.KYC_DOCUMENT, WHAT, OWNER))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    private static void signIn(String token) {
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(TestTokens.decoder().decode(token)));
    }
}
