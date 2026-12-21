package jp.neec.aitutor.api;

import java.nio.charset.StandardCharsets;
import java.util.List;
import jp.neec.aitutor.teacher.TeacherService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 教員の画面の API。教員かどうかは SecurityConfig で判定する（教員でなければ 403） */
@RestController
@RequestMapping("/api/teacher")
public class TeacherController {

    private final TeacherService teacher;

    public TeacherController(TeacherService teacher) {
        this.teacher = teacher;
    }

    @GetMapping("/students")
    public List<TeacherService.Student> students() {
        return teacher.students();
    }

    /** 学生の単元の学習と、それぞれの評価の経過（古い順。最新が代表） */
    @GetMapping("/students/{userId}/studies")
    public List<TeacherService.Study> studies(@PathVariable long userId) {
        return teacher.studies(userId);
    }

    @GetMapping("/evaluations/{id}")
    public TeacherService.EvaluationDetail evaluation(@PathVariable long id) {
        return teacher.evaluation(id);
    }

    @GetMapping("/grades.csv")
    public ResponseEntity<byte[]> gradesCsv() {
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("grades.csv").build().toString())
                .body(teacher.gradesCsv().getBytes(StandardCharsets.UTF_8));
    }
}
