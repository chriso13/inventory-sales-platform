package com.isp.reporting.repo;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The generated PDF / Excel bytes, kept in the database next to the report row. */
@Repository
public class ReportFileStore {

    public record FileMeta(String format, String filename, long sizeBytes) { }

    public record FileContent(String filename, byte[] content) { }

    private final JdbcTemplate jdbc;

    public ReportFileStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void save(UUID reportId, String format, String filename, byte[] content) {
        jdbc.update("""
                insert into report_files (report_id, format, filename, content, size_bytes) values (?, ?, ?, ?, ?)
                on conflict (report_id, format) do update set filename = excluded.filename,
                    content = excluded.content, size_bytes = excluded.size_bytes
                """, reportId, format, filename, content, (long) content.length);
    }

    public List<FileMeta> list(UUID reportId) {
        return jdbc.query("select format, filename, size_bytes from report_files where report_id = ? order by format",
                (rs, i) -> new FileMeta(rs.getString(1), rs.getString(2), rs.getLong(3)), reportId);
    }

    public Optional<FileContent> find(UUID reportId, String format) {
        return jdbc.query("select filename, content from report_files where report_id = ? and format = ?",
                (rs, i) -> new FileContent(rs.getString(1), rs.getBytes(2)), reportId, format).stream().findFirst();
    }
}
