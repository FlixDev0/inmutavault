package flixstack.inmutavault.storage;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

import java.net.URI;

public class MinioDownloader {
    private final S3Client s3Client;
    private final String bucketName;

    public MinioDownloader(String endpoint, String accessKey, String secretKey, String bucketName) {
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
     * Opens a streaming download from MinIO. The SDK handles this natively
     * as a real InputStream — no manual multipart logic needed here, since
     * S3 GetObject already streams the response body directly.
     *
     * @param objectKey the backup file name inside the bucket
     * @return a stream of the encrypted bytes, ready to be decrypted
     */
    public ResponseInputStream<GetObjectResponse> openDownloadStream(String objectKey) {
        GetObjectRequest request = GetObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey)
                .build();

        return s3Client.getObject(request);
    }

}
