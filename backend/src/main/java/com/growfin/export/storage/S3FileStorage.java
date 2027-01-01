package com.growfin.export.storage;

import jakarta.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

@Service
@ConditionalOnProperty(name = "app.storage.mode", havingValue = "s3", matchIfMissing = true)
public class S3FileStorage implements FileStorage {

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final String bucket;

    public S3FileStorage(StorageProperties props) {
        this.bucket = props.bucket();
        Region region = Region.of(props.region() == null || props.region().isBlank() ? "us-east-1" : props.region());
        AwsCredentialsProvider credentials = credentialsProvider(props);
        S3Configuration s3Config = S3Configuration.builder()
                .pathStyleAccessEnabled(props.pathStyle())
                .build();

        S3ClientBuilder clientBuilder = S3Client.builder()
                .region(region)
                .credentialsProvider(credentials)
                .serviceConfiguration(s3Config);
        if (hasText(props.endpoint())) {
            clientBuilder.endpointOverride(URI.create(props.endpoint()));
        }
        this.s3Client = clientBuilder.build();

        S3Presigner.Builder presignerBuilder = S3Presigner.builder()
                .region(region)
                .credentialsProvider(credentials)
                .serviceConfiguration(s3Config);
        String publicEndpoint = hasText(props.publicEndpoint()) ? props.publicEndpoint() : props.endpoint();
        if (hasText(publicEndpoint)) {
            presignerBuilder.endpointOverride(URI.create(publicEndpoint));
        }
        this.s3Presigner = presignerBuilder.build();
    }

    @Override
    public void uploadGzipCsv(String key, Path file, long sizeBytes, String downloadFilename) {
        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType("text/csv; charset=utf-8")
                .contentEncoding("gzip")
                .contentDisposition("attachment; filename=\"" + safeFilename(downloadFilename) + "\"")
                .contentLength(sizeBytes)
                .build();
        s3Client.putObject(request, RequestBody.fromFile(file));
    }

    @Override
    public PresignedDownload presignDownloadUrl(String key, Duration ttl, String downloadFilename) {
        Duration effectiveTtl = ttl.isNegative() || ttl.isZero() ? Duration.ofSeconds(1) : ttl;
        GetObjectRequest getRequest = GetObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .responseContentType("text/csv; charset=utf-8")
                .responseContentDisposition("attachment; filename=\"" + safeFilename(downloadFilename) + "\"")
                .build();

        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(effectiveTtl)
                .getObjectRequest(getRequest)
                .build();

        var presigned = s3Presigner.presignGetObject(presignRequest);
        return new PresignedDownload(
                presigned.url(),
                OffsetDateTime.ofInstant(presigned.expiration(), ZoneOffset.UTC)
        );
    }

    @Override
    public void delete(String key) {
        s3Client.deleteObject(DeleteObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .build());
    }

    @PreDestroy
    void close() {
        s3Presigner.close();
        s3Client.close();
    }

    private static AwsCredentialsProvider credentialsProvider(StorageProperties props) {
        if (hasText(props.accessKey()) && hasText(props.secretKey())) {
            return StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(props.accessKey(), props.secretKey()));
        }
        return DefaultCredentialsProvider.create();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String safeFilename(String filename) {
        return filename == null ? "export.csv" : filename.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
