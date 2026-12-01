package com.microlift.mediaservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.microlift.common.error.ResourceNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;

class LocalStorageServiceImplTest {

    private static final byte[] CONTENT = {1, 2, 3, 4};

    @TempDir
    Path uploadDir;

    private LocalStorageServiceImpl storage;

    @BeforeEach
    void setUp() {
        storage = new LocalStorageServiceImpl(uploadDir.toString(), "https://files.example.com/",
                Set.of("png", "jpg", "pdf"));
        storage.init();
    }

    @Test
    void aStoredFileGetsAGeneratedNameAndAPublicAddress() throws IOException {
        String url = storage.store(new MockMultipartFile("file", "My Photo.PNG", "image/png", CONTENT));

        assertThat(url).startsWith("https://files.example.com/api/media/files/").endsWith(".png")
                .doesNotContain("My Photo");
        Resource stored = storage.load(url.substring(url.lastIndexOf('/') + 1));
        assertThat(stored.getContentAsByteArray()).isEqualTo(CONTENT);
    }

    @Test
    void theClientFileNameIsNeverUsedAsAPath() throws IOException {
        storage.store(new MockMultipartFile("file", "../../escape.png", "image/png", CONTENT));

        try (var files = Files.list(uploadDir)) {
            assertThat(files).hasSize(1);
        }
        assertThat(uploadDir.getParent().resolve("escape.png")).doesNotExist();
    }

    @Test
    void fileTypesOutsideTheAllowListAreRefused() {
        for (String name : new String[] {"run.exe", "page.html", "drawing.svg", "noextension", "photo.png.sh"}) {
            assertThatThrownBy(() -> storage.store(new MockMultipartFile("file", name, "application/octet-stream", CONTENT)))
                    .as(name)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void anEmptyFileIsRefused() {
        assertThatThrownBy(() -> storage.store(new MockMultipartFile("file", "empty.png", "image/png", new byte[0])))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aMissingFileIsNotFound() {
        assertThatThrownBy(() -> storage.load("nothing-here.png")).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aNameCannotClimbOutOfTheUploadFolder() throws IOException {
        Path outside = Files.write(uploadDir.getParent().resolve("outside-" + System.nanoTime() + ".txt"), CONTENT);
        try {
            assertThatThrownBy(() -> storage.load("../" + outside.getFileName()))
                    .isInstanceOf(ResourceNotFoundException.class);
        } finally {
            Files.deleteIfExists(outside);
        }
    }
}
