package flixstack.inmutavault.storage;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MinioUploader {
    private static final Logger log = LoggerFactory.getLogger(MinioUploader.class);


    private final S3Client s3Client;
    private final String bucketName;
    private final ExecutorService uploadExecutor = Executors.newSingleThreadExecutor();
    // 10MB per part. Must be >= 5MB (S3/MinIO minimum), except for the last part.
    private static final int PART_SIZE_BYTES = 10 * 1024 * 1024;

    public MinioUploader(String endpoint, String accessKey, String secretKey, String bucketName) {
        this.bucketName = bucketName;

        this.s3Client = S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(accessKey, secretKey)))
                .forcePathStyle(true)
                .build();
    }

    /**
     * Opens a pipe to MinIO: returns an OutputStream where the caller writes
     * encrypted+hashed bytes. A background thread reads from the other end
     * of the pipe and uploads the data as a multipart upload, part by part,
     * without ever knowing the total size in advance.
     *
     * @param objectKey the destination file name inside the bucket
     * @return an OutputStream to write bytes into; upload happens in the background
     */
    public PipedOutputStream openUploadStream(String objectKey) throws IOException {
        PipedOutputStream pipedOutput = new PipedOutputStream();
        PipedInputStream pipedInput = new PipedInputStream(pipedOutput, 8192);

        CompletableFuture.runAsync(() -> uploadUsingMultipart(objectKey, pipedInput), uploadExecutor)
                .exceptionally(ex -> {
                    log.error("Multipart upload failed for object key: {}", objectKey, ex);
                    try {
                        pipedInput.close();
                    } catch (IOException closeEx) {
                        log.error("Failed to close piped input stream after upload failure", closeEx);
                    }
                    return null;
                });

        return pipedOutput;
    }
    private void uploadUsingMultipart(String objectKey, InputStream sourceStream) {
        log.info("Initiating multipart upload for object key: {}", objectKey);

        CreateMultipartUploadRequest createRequest = CreateMultipartUploadRequest.builder()
                .bucket(bucketName)
                .key(objectKey)
                .build();

        CreateMultipartUploadResponse createResponse = s3Client.createMultipartUpload(createRequest);
        String uploadId = createResponse.uploadId();
        log.debug("Multipart upload started. Upload ID: {}", uploadId);

        List<CompletedPart> completedParts = new ArrayList<>();
        int partNumber = 1;

        try {
            byte[] buffer = new byte[PART_SIZE_BYTES];

            while (true) {
                int bytesRead = readFullyOrUntilEnd(sourceStream, buffer);
                if (bytesRead == 0) {
                    break;
                }

                UploadPartRequest uploadPartRequest = UploadPartRequest.builder()
                        .bucket(bucketName)
                        .key(objectKey)
                        .uploadId(uploadId)
                        .partNumber(partNumber)
                        .build();

                UploadPartResponse uploadPartResponse = s3Client.uploadPart(
                        uploadPartRequest,
                        RequestBody.fromByteBuffer(java.nio.ByteBuffer.wrap(buffer, 0, bytesRead))
                );

                completedParts.add(CompletedPart.builder()
                        .partNumber(partNumber)
                        .eTag(uploadPartResponse.eTag())
                        .build());

                log.debug("Uploaded part {} ({} bytes) for object key: {}", partNumber, bytesRead, objectKey);
                partNumber++;
            }

            CompleteMultipartUploadRequest completeRequest = CompleteMultipartUploadRequest.builder()
                    .bucket(bucketName)
                    .key(objectKey)
                    .uploadId(uploadId)
                    .multipartUpload(CompletedMultipartUpload.builder()
                            .parts(completedParts)
                            .build())
                    .build();

            s3Client.completeMultipartUpload(completeRequest);
            log.info("Multipart upload completed successfully. Object key: {}, total parts: {}", objectKey, completedParts.size());

        } catch (Exception ex) {
            log.error("Multipart upload failed for object key: {}. Aborting upload ID: {}", objectKey, uploadId, ex);
            try {
                s3Client.abortMultipartUpload(AbortMultipartUploadRequest.builder()
                        .bucket(bucketName)
                        .key(objectKey)
                        .uploadId(uploadId)
                        .build());
            } catch (Exception abortEx) {
                log.error("Failed to abort multipart upload {} after original failure", uploadId, abortEx);
            }
            throw new RuntimeException("Multipart upload failed and was aborted", ex);
        }
    }
    /**
     * Reads from the stream until the buffer is full OR the stream ends,
     * whichever comes first. Needed because InputStream.read() does not
     * guarantee filling the entire buffer in a single call.
     *
     * @return the number of bytes actually read (0 means end of stream reached with no data)
     */
    private int readFullyOrUntilEnd(InputStream stream, byte[] buffer) throws IOException {
        int totalRead = 0;
        while (totalRead < buffer.length) {
            int read = stream.read(buffer, totalRead, buffer.length - totalRead);
            if (read == -1) {
                break; // end of stream
            }
            totalRead += read;
        }
        return totalRead;
    }

    public void shutdown() {
        uploadExecutor.shutdown();
    }
}
