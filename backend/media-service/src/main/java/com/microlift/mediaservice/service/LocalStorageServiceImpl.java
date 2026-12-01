package com.microlift.mediaservice.service;

import com.microlift.common.error.ResourceNotFoundException;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/** Keeps uploaded files on local disk. Replaced by object storage in the files phase. */
@Service
public class LocalStorageServiceImpl implements StorageService {

    private final String uploadDir;
    private final String publicBaseUrl;
    private final Set<String> allowedExtensions;

    private Path fileStorageLocation;

    public LocalStorageServiceImpl(
            @Value("${microlift.media.upload-dir:microlift-uploads}") String uploadDir,
            @Value("${microlift.media.public-base-url:http://localhost:8080}") String publicBaseUrl,
            @Value("${microlift.media.allowed-extensions:png,jpg,jpeg,gif,webp,bmp,pdf}") Set<String> allowedExtensions) {
        this.uploadDir = uploadDir;
        this.publicBaseUrl = publicBaseUrl.endsWith("/")
                ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1) : publicBaseUrl;
        this.allowedExtensions = allowedExtensions;
    }

    @PostConstruct
    public void init() {
        this.fileStorageLocation = Paths.get(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.fileStorageLocation);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not create the upload directory", ex);
        }
    }

    @Override
    public String store(MultipartFile file) {
        // The stored name is generated: the name sent by the client is never used as a path.
        String fileName = UUID.randomUUID() + "." + allowedExtension(file);
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, this.fileStorageLocation.resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not store the uploaded file", ex);
        }
        return publicBaseUrl + "/api/media/files/" + fileName;
    }

    @Override
    public Resource load(String fileName) {
        Path filePath = this.fileStorageLocation.resolve(fileName).normalize();
        // A name that climbs out of the upload directory is treated as not found.
        if (!filePath.startsWith(this.fileStorageLocation) || !Files.isRegularFile(filePath)) {
            throw new ResourceNotFoundException("File not found");
        }
        try {
            return new UrlResource(filePath.toUri());
        } catch (MalformedURLException ex) {
            throw new ResourceNotFoundException("File not found");
        }
    }

    private String allowedExtension(MultipartFile file) {
        String name = file.getOriginalFilename();
        String extension = name != null && name.contains(".")
                ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)
                : "";
        if (file.isEmpty() || !allowedExtensions.contains(extension)) {
            throw new IllegalArgumentException("This file type is not accepted. Upload an image or a PDF.");
        }
        return extension;
    }
}
