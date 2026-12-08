-- Dấu vân tay dữ liệu của một rạp: mỗi bảng có tenant_id trong core/booking một dòng "bảng|md5".
-- __B__ được thay bằng tenant id trước khi chạy; cần superuser (bỏ qua RLS).
select format('select %L || ''|'' || coalesce(md5(string_agg(md5(t::text), '''' order by md5(t::text))), ''-'') from %I.%I t where tenant_id = %L',
              c.table_schema || '.' || c.table_name, c.table_schema, c.table_name, '__B__')
from information_schema.columns c
join information_schema.tables t on t.table_schema = c.table_schema and t.table_name = c.table_name and t.table_type = 'BASE TABLE'
where c.column_name = 'tenant_id' and c.table_schema in ('core', 'booking')
order by c.table_schema, c.table_name
\gexec
select 'core.tenant|' || md5(t::text) from core.tenant t where id = '__B__';
