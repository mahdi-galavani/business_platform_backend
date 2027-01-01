package com.weecan.platform.service.academy;

import com.weecan.platform.model.identity.TenantContext;
import com.weecan.platform.service.storefront.StorefrontPhotos;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class SimpleCourses {
    private final JdbcTemplate jdbc;
    private final AcademyService academy;
    private final StorefrontPhotos photos;

    public SimpleCourses(JdbcTemplate jdbc, AcademyService academy, StorefrontPhotos photos) {
        this.jdbc = jdbc;
        this.academy = academy;
        this.photos = photos;
    }

    public record Input(String title, String teacher, String description, LocalDate startsOn,
                        String format, Long price, Long salePrice, Long deposit, boolean active,
                        List<String> gallery, String videoMode, String youtube) {}

    public void save(TenantContext context, UUID classId, Input input, byte[] video) {
        String tenant = context.tenantId().toString();
        boolean online = "آنلاین".equals(input.format());
        if ((!online && !"حضوری".equals(input.format())) || input.startsOn()==null ||
                input.price()==null || input.price()<0 || input.price()>100000000000L ||
                input.salePrice()!=null && (input.salePrice()<0 || input.salePrice()>=input.price())) throw invalid();
        long price = input.salePrice()==null ? input.price() : input.salePrice();
        if (online && price==0 || input.deposit()!=null && (online || input.deposit()<=0 || input.deposit()>=price)) throw invalid();
        String title = text(input.title(),200);
        String teacher = text(input.teacher(),200);
        String description = text(input.description(),60000);
        LocalDate end = LocalDate.of(9999,12,31);
        if (classId==null) {
            UUID trace = UUID.randomUUID();
            UUID course = academy.saveCourse(context,null,new AcademyService.CourseInput(title,"عمومی",
                    description,BigDecimal.valueOf(price),"IRT",null,null,input.gallery()),trace);
            UUID person = academy.savePerson(context,null,new AcademyService.PersonInput(teacher,false,true,null),trace);
            UUID term = academy.saveTerm(context,null,new AcademyService.TermInput(title,input.startsOn(),end),trace);
            classId = academy.createClass(context,new AcademyService.ClassInput(course,term,person,100000),trace);
        } else {
            String key = classId.toString();
            var links = jdbc.queryForList("""
                    SELECT course_id,instructor_id,term_id,public_format FROM academy_class
                    WHERE tenant_id=? AND id=? AND simple_course=TRUE AND status='OPEN' FOR UPDATE
                    """,tenant,key);
            if (links.isEmpty()) throw invalid();
            var row = links.getFirst();
            if (!input.format().equals(row.get("public_format")) && jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM academy_application WHERE tenant_id=? AND class_id=?)
                        OR EXISTS(SELECT 1 FROM academy_enrollment WHERE tenant_id=? AND class_id=?)
                    """,Boolean.class,tenant,key,tenant,key)) throw invalid();
            String course = row.get("course_id").toString();
            jdbc.update("UPDATE academy_course SET title=?,syllabus=?,tuition=? WHERE tenant_id=? AND id=?",
                    title,description,price,tenant,course);
            jdbc.update("UPDATE academy_term SET name=?,starts_on=? WHERE tenant_id=? AND id=?",
                    title,input.startsOn(),tenant,row.get("term_id"));
            jdbc.update("UPDATE academy_person SET display_name=? WHERE tenant_id=? AND id=?",
                    teacher,tenant,row.get("instructor_id"));
            photos.replaceCourse(tenant,course,input.gallery());
        }
        String key = classId.toString();
        jdbc.update("""
                UPDATE academy_class SET simple_course=TRUE,public_format=?,public_category='دوره‌ها',
                    tuition=?,original_price=?,deposit=?,published=? WHERE tenant_id=? AND id=?
                """,input.format(),price,input.salePrice()==null ? null : input.price(),input.deposit(),input.active(),tenant,key);
        if (!online || !"keep".equals(input.videoMode())) {
            jdbc.update("DELETE FROM academy_video WHERE tenant_id=? AND class_id=?",tenant,key);
            if (online && "upload".equals(input.videoMode())) {
                if (video==null || video.length<12 || video.length>52428800 ||
                        java.nio.ByteBuffer.wrap(video).getInt(4)!=0x66747970) throw invalid();
                jdbc.update("INSERT INTO academy_video(tenant_id,class_id,payload) VALUES (?,?,?)",tenant,key,video);
            } else if (online && "youtube".equals(input.videoMode())) {
                var matcher = java.util.regex.Pattern.compile(
                        "https://(?:(?:www[.]|m[.])?youtube[.]com/(?:watch[?]v=|embed/|shorts/)|youtu[.]be/)([A-Za-z0-9_-]{11})(?:[?&#].*)?")
                        .matcher(text(input.youtube(),500));
                if (!matcher.matches()) throw invalid();
                jdbc.update("INSERT INTO academy_video(tenant_id,class_id,youtube_id) VALUES (?,?,?)",tenant,key,matcher.group(1));
            } else if (online && !"none".equals(input.videoMode())) throw invalid();
        }
    }

    public record Video(String youtube, byte[] payload) {}

    @Transactional(readOnly=true)
    public Video video(TenantContext context, UUID enrollment) {
        return jdbc.query("""
                SELECT v.youtube_id,v.payload FROM academy_customer_person cp
                JOIN academy_enrollment e ON e.tenant_id=cp.tenant_id AND e.student_id=cp.person_id
                JOIN academy_application a ON a.tenant_id=e.tenant_id AND a.student_id=e.student_id
                    AND a.class_id=e.class_id AND a.enrollment_id=e.id
                JOIN academy_video v ON v.tenant_id=e.tenant_id AND v.class_id=e.class_id
                JOIN academy_class c ON c.tenant_id=e.tenant_id AND c.id=e.class_id
                JOIN tenant_module m ON m.tenant_id=e.tenant_id AND m.module_key='academy' AND m.enabled=TRUE
                WHERE cp.tenant_id=? AND cp.user_id=? AND e.id=? AND e.status IN ('ENROLLED','COMPLETED')
                    AND c.public_format='آنلاین' AND c.status<>'CANCELLED' AND a.status='APPROVED'
                    AND a.plan_code='FULL' AND a.payment_ref IS NOT NULL AND a.requested_amount=e.tuition AND e.tuition>0
                """,(rs,index) -> new Video(rs.getString(1),rs.getBytes(2)),context.tenantId().toString(),
                context.actorId().toString(),enrollment.toString()).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
    }

    private static String text(String value,int limit) {
        if (value==null || value.isBlank() || value.length()>limit) throw invalid();
        return value.strip();
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid course");
    }
}
