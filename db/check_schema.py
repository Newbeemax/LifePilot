"""Run from repository root. Creates and removes only a new disposable schema."""
from pathlib import Path
import subprocess
import uuid

name = "lp_check_" + uuid.uuid4().hex
def query(sql, error=None, select=True):
    result = subprocess.run([
        "docker", "compose", "exec", "-T", "mysql", "sh", "-c",
        "MYSQL_PWD=$(cat /run/secrets/root_password) mysql -uroot -BN --default-character-set=utf8mb4"
    ], input=(("USE "+name+";\n" if select else "")+sql).encode(), capture_output=True)
    if error:
        if not result.returncode or f"ERROR {error} ".encode() not in result.stderr:
            raise RuntimeError((sql, result.stderr))
    elif result.returncode:
        raise RuntimeError(result.stderr)
    return result.stdout.decode().strip()

query("CREATE DATABASE "+name, select=False)
try:
    query(Path("db/V001__initial.sql").read_text(encoding="utf8"))
    assert query("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()") == "18"
    query("""INSERT INTO recurrence_rule VALUES(1,'Australia/Melbourne','2026-12-01',NULL,127,'{}');
    INSERT INTO task(request_key,title,rule_id,original_day) VALUES(UUID_TO_BIN(UUID()),'周报',1,'2026-12-25');
    INSERT INTO task(request_key,title,parent_id) VALUES(UUID_TO_BIN(UUID()),'核对',1);
    INSERT INTO task_dependency VALUES(2,1);
    INSERT INTO daily_plan(local_day,revision,is_current) VALUES('2026-12-25',1,1);
    INSERT INTO task_session(task_id,start_at) VALUES(1,NOW(3));
    INSERT INTO intervention VALUES(1,1,'start','queued',NOW(3),NULL);
    INSERT INTO intervention VALUES(2,1,'start','shown',NOW(3),NOW(3));
    INSERT INTO feedback VALUES(2,'later',NOW(3));""")
    for sql, err in [
        ("INSERT INTO task(request_key,title,rule_id,original_day) VALUES(UUID_TO_BIN(UUID()),'duplicate',1,'2026-12-25')",1062),
        ("INSERT INTO task_dependency VALUES(1,1)",3819),
        ("INSERT INTO task_dependency VALUES(1,999)",1452),
        ("UPDATE task SET manual=5 WHERE id=1",3819),
        ("INSERT INTO daily_plan(local_day,revision,is_current) VALUES('2026-12-25',2,1)",1062),
        ("INSERT INTO task_session(task_id,start_at) VALUES(1,NOW(3))",1062),
        ("INSERT INTO feedback VALUES(2,'reject',NOW(3))",1062),
        ("INSERT INTO activity_event VALUES(UUID_TO_BIN(UUID()),CURRENT_DATE,NULL,'app',NOW(3),NOW(3))",3819)
    ]:
        query(sql,err)
    tx = """START TRANSACTION;
    UPDATE task SET state='completed' WHERE id=1;
    UPDATE task_session SET end_at=NOW(3) WHERE task_id=1;
    INSERT INTO outcome(task_id,decision,decided_at) VALUES(1,'completed',NOW(3));
    UPDATE intervention SET status='withdrawn' WHERE id=1;
    """
    for action, expected in [('ROLLBACK','pending:1:0:queued'),('COMMIT','completed:0:1:withdrawn')]:
        assert query(tx+action+"""; SELECT CONCAT_WS(':',state,
        (SELECT COUNT(*) FROM task_session WHERE end_at IS NULL),
        (SELECT COUNT(*) FROM outcome),(SELECT status FROM intervention WHERE id=1))
        FROM task WHERE id=1""")==expected
    print("PASS: 18 tables, 8 rejected writes, rollback and commit")
finally:
    query("DROP DATABASE "+name, select=False)
