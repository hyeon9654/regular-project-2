package credit.workflow;

import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** Explicit JDBC shares the financial engine's DataSource and transaction manager. */
public final class WorkflowStore {
    final JdbcTemplate jdbc;
    public WorkflowStore(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public List<Map<String,Object>> rows(String sql,Object... args) {
        return jdbc.query(sql,(rs,index)->{
            Map<String,Object> row=new LinkedHashMap<>();
            for(int i=1;i<=rs.getMetaData().getColumnCount();i++) {
                Object value=rs.getObject(i);
                if(value instanceof Timestamp t) value=t.toInstant().toString();
                else if(value instanceof java.sql.Date d) value=d.toLocalDate().toString();
                else if(value instanceof UUID u) value=u.toString();
                else if(value!=null && value.getClass().getName().equals("org.postgresql.util.PGobject")) value=value.toString();
                row.put(rs.getMetaData().getColumnLabel(i),value);
            }
            return row;
        },args);
    }
    public Map<String,Object> one(String sql,Object... args) {
        var rows=rows(sql,args);
        if(rows.isEmpty()) throw new WorkflowFailure("APPLICATION_NOT_FOUND",404);
        return rows.get(0);
    }
}
