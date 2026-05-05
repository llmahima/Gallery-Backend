package gallery.Backend.controller;

import gallery.Backend.dto.ListFilesResponse;
import gallery.Backend.service.MinioService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/files")
public class FileController {

    @Autowired
    private MinioService minioService;

    @Value("${minio.bucket-name}")
    private String bucketName;

    @GetMapping("/upload-url")
    public ResponseEntity<String> getUploadUrl(@RequestParam String filename) {
        try {
            String url = minioService.generateUploadPresignedUrl(bucketName, filename);
            return ResponseEntity.ok(url);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(e.getMessage());
        }
    }

    @GetMapping("/download-url")
    public ResponseEntity<String> getDownloadUrl(
            @RequestParam String filename,
            @RequestParam(defaultValue = "false") boolean preview
    ) {
        try {
            String url = minioService.generateDownloadPresignedUrl(bucketName, filename, preview);
            return ResponseEntity.ok(url);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(e.getMessage());
        }
    }

    @GetMapping("/list")
    public ResponseEntity<ListFilesResponse> listFiles(@RequestParam(required = false) String folder) {
        try {
            ListFilesResponse response = minioService.listFiles(bucketName, folder);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @GetMapping("/download-folder-zip")
    public void downloadFolderZip(@RequestParam String folder, HttpServletResponse response) {
        try {
            response.setContentType("application/zip");
            response.setHeader("Content-Disposition", "attachment; filename=\"" + folder.replace("/", "_") + ".zip\"");
            minioService.downloadFolderZip(bucketName, folder, response.getOutputStream());
        } catch (Exception e) {
            response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }

    @GetMapping("/trash")
    public ResponseEntity<List<String>> listTrash() {
        try {
            List<String> files = minioService.listTrashFiles(bucketName);
            return ResponseEntity.ok(files);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    @DeleteMapping("/soft-delete")
    public ResponseEntity<String> softDelete(@RequestParam String filename) {
        try {
            minioService.softDelete(bucketName, filename);
            return ResponseEntity.ok("File moved to trash");
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(e.getMessage());
        }
    }

    @PutMapping("/restore")
    public ResponseEntity<String> restore(@RequestParam String filename) {
        try {
            minioService.restoreFile(bucketName, filename);
            return ResponseEntity.ok("File restored");
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(e.getMessage());
        }
    }

    @DeleteMapping("/permanent-delete")
    public ResponseEntity<String> permanentDelete(@RequestParam String filename) {
        try {
            minioService.permanentDelete(bucketName, filename);
            return ResponseEntity.ok("File deleted permanently");
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(e.getMessage());
        }
    }

    @DeleteMapping("/empty-trash")
    public ResponseEntity<String> emptyTrash() {
        try {
            minioService.emptyTrash(bucketName);
            return ResponseEntity.ok("Trash emptied successfully");
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(e.getMessage());
        }
    }
}
