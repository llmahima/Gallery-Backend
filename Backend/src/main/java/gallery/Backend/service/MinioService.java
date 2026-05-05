package gallery.Backend.service;

import gallery.Backend.dto.ListFilesResponse;
import io.minio.*;
import io.minio.http.Method;
import io.minio.messages.DeleteError;
import io.minio.messages.DeleteObject;
import io.minio.messages.Item;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class MinioService {

    @Autowired
    private MinioClient minioClient;

    public String generateUploadPresignedUrl(String bucketName, String filename) throws Exception {
        createBucketIfNotExists(bucketName);
        return minioClient.getPresignedObjectUrl(
                GetPresignedObjectUrlArgs.builder()
                        .method(Method.PUT)
                        .bucket(bucketName)
                        .object(filename)
                        .expiry(1, TimeUnit.HOURS)
                        .build()
        );
    }

    public String generateDownloadPresignedUrl(String bucketName, String filename, boolean inline) throws Exception {
        String displayName = filename.contains("/") ? filename.substring(filename.lastIndexOf("/") + 1) : filename;
        String disposition = inline ? "inline" : "attachment; filename=\"" + displayName + "\"";
        
        java.util.Map<String, String> queryParams = new java.util.HashMap<>();
        queryParams.put("response-content-disposition", disposition);
        
        if (inline) {
            String ext = filename.toLowerCase();
            if (ext.endsWith(".pdf")) queryParams.put("response-content-type", "application/pdf");
            else if (ext.endsWith(".jpg") || ext.endsWith(".jpeg")) queryParams.put("response-content-type", "image/jpeg");
            else if (ext.endsWith(".png")) queryParams.put("response-content-type", "image/png");
            else if (ext.endsWith(".gif")) queryParams.put("response-content-type", "image/gif");
            else if (ext.endsWith(".webp")) queryParams.put("response-content-type", "image/webp");
            else if (ext.endsWith(".mp4")) queryParams.put("response-content-type", "video/mp4");
        }

        return minioClient.getPresignedObjectUrl(
                GetPresignedObjectUrlArgs.builder()
                        .method(Method.GET)
                        .bucket(bucketName)
                        .object(filename)
                        .expiry(1, TimeUnit.HOURS)
                        .extraQueryParams(queryParams)
                        .build()
        );
    }

    public ListFilesResponse listFiles(String bucketName, String prefix) throws Exception {
        List<String> folders = new ArrayList<>();
        List<String> files = new ArrayList<>();
        
        String effectivePrefix = (prefix == null || prefix.isEmpty()) ? "" : prefix;
        if (!effectivePrefix.isEmpty() && !effectivePrefix.endsWith("/")) {
            effectivePrefix += "/";
        }

        Iterable<Result<Item>> results = minioClient.listObjects(
                ListObjectsArgs.builder()
                        .bucket(bucketName)
                        .prefix(effectivePrefix)
                        .delimiter("/")
                        .build()
        );

        for (Result<Item> result : results) {
            Item item = result.get();
            String name = item.objectName();
            
            if (item.isDir()) {
                if (!name.equals("trash/")) {
                    folders.add(name);
                }
            } else {
                files.add(name);
            }
        }
        return new ListFilesResponse(folders, files);
    }

    public List<String> listTrashFiles(String bucketName) throws Exception {
        List<String> filenames = new ArrayList<>();
        Iterable<Result<Item>> results = minioClient.listObjects(
                ListObjectsArgs.builder()
                        .bucket(bucketName)
                        .prefix("trash/")
                        .recursive(true)
                        .build()
        );
        for (Result<Item> result : results) {
            Item item = result.get();
            filenames.add(item.objectName());
        }
        return filenames;
    }

    public void softDelete(String bucketName, String filename) throws Exception {
        String targetName = "trash/" + filename;
        moveFile(bucketName, filename, targetName);
    }

    public void restoreFile(String bucketName, String filename) throws Exception {
        if (filename.startsWith("trash/")) {
            String targetName = filename.substring(6); // remove "trash/"
            moveFile(bucketName, filename, targetName);
        }
    }

    public void permanentDelete(String bucketName, String filename) throws Exception {
        minioClient.removeObject(
                RemoveObjectArgs.builder()
                        .bucket(bucketName)
                        .object(filename)
                        .build()
        );
    }

    public void emptyTrash(String bucketName) throws Exception {
        Iterable<Result<Item>> results = minioClient.listObjects(
                ListObjectsArgs.builder()
                        .bucket(bucketName)
                        .prefix("trash/")
                        .recursive(true)
                        .build()
        );
        
        List<DeleteObject> objects = new ArrayList<>();
        for (Result<Item> result : results) {
            objects.add(new DeleteObject(result.get().objectName()));
        }
        
        if (!objects.isEmpty()) {
            Iterable<Result<DeleteError>> errors = minioClient.removeObjects(
                    RemoveObjectsArgs.builder()
                            .bucket(bucketName)
                            .objects(objects)
                            .build()
            );
            for (Result<DeleteError> error : errors) {
                System.err.println("Error deleting object " + error.get().objectName() + "; " + error.get().message());
            }
        }
    }

    public void downloadFolderZip(String bucketName, String folderPrefix, OutputStream os) throws Exception {
        String prefix = folderPrefix.endsWith("/") ? folderPrefix : folderPrefix + "/";
        
        try (ZipOutputStream zos = new ZipOutputStream(os)) {
            Iterable<Result<Item>> results = minioClient.listObjects(
                    ListObjectsArgs.builder()
                            .bucket(bucketName)
                            .prefix(prefix)
                            .recursive(true)
                            .build()
            );

            for (Result<Item> result : results) {
                Item item = result.get();
                if (item.isDir()) continue;

                String objectName = item.objectName();
                String entryName = objectName.substring(prefix.length());
                if (entryName.isEmpty()) continue;

                ZipEntry zipEntry = new ZipEntry(entryName);
                zos.putNextEntry(zipEntry);

                try (InputStream is = minioClient.getObject(
                        GetObjectArgs.builder()
                                .bucket(bucketName)
                                .object(objectName)
                                .build())) {
                    byte[] buffer = new byte[8192];
                    int length;
                    while ((length = is.read(buffer)) > 0) {
                        zos.write(buffer, 0, length);
                    }
                }
                zos.closeEntry();
            }
            zos.finish();
        }
    }

    public void createBucketIfNotExists(String bucketName) throws Exception {
        boolean found = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
        if (!found) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
        }
    }

    private void moveFile(String bucketName, String sourceName, String targetName) throws Exception {
        minioClient.copyObject(
                CopyObjectArgs.builder()
                        .bucket(bucketName)
                        .object(targetName)
                        .source(CopySource.builder()
                                .bucket(bucketName)
                                .object(sourceName)
                                .build())
                        .build()
        );
        minioClient.removeObject(
                RemoveObjectArgs.builder()
                        .bucket(bucketName)
                        .object(sourceName)
                        .build()
        );
    }
}
