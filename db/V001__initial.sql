-- LifePilot V001 | MySQL 8.4 | one empty schema per local account
-- Select the target schema before running. DDL commits implicitly.
SET NAMES utf8mb4;
SET time_zone = '+00:00';

CREATE TABLE local_profile (
  id TINYINT PRIMARY KEY CHECK (id = 1),
  subject_id VARBINARY(128) NOT NULL UNIQUE,
  zone_name VARCHAR(64) NOT NULL,
  preferences JSON NOT NULL,
  sensing_paused BOOLEAN NOT NULL DEFAULT TRUE CHECK (sensing_paused IN (0,1)),
  last_prompt_day DATE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE consent (
  scope ENUM('foreground','active','idle','cloud_ai') PRIMARY KEY,
  enabled BOOLEAN NOT NULL DEFAULT FALSE CHECK (enabled IN (0,1)),
  changed_at DATETIME(3) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE excluded_app (
  app_key VARBINARY(255) PRIMARY KEY
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE goal (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  title VARCHAR(255) NOT NULL,
  archived_at DATETIME(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE recurrence_rule (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  zone_name VARCHAR(64) NOT NULL,
  starts_on DATE NOT NULL,
  ends_on DATE,
  weekdays TINYINT UNSIGNED NOT NULL CHECK (weekdays BETWEEN 1 AND 127),
  template JSON NOT NULL,
  CHECK (ends_on IS NULL OR ends_on >= starts_on)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE skipped_day (
  rule_id BIGINT NOT NULL,
  original_day DATE NOT NULL,
  PRIMARY KEY (rule_id, original_day),
  FOREIGN KEY (rule_id) REFERENCES recurrence_rule(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE task (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  request_key BINARY(16) NOT NULL UNIQUE,
  title VARCHAR(255) NOT NULL,
  goal_id BIGINT,
  parent_id BIGINT,
  rule_id BIGINT,
  original_day DATE,
  state ENUM('pending','active','paused','partial','completed','cancelled') NOT NULL DEFAULT 'pending',
  due_at DATETIME(3),
  fixed_start DATETIME(3),
  fixed_end DATETIME(3),
  suggested TINYINT NOT NULL DEFAULT 2 CHECK (suggested BETWEEN 1 AND 3),
  reason VARCHAR(255),
  manual TINYINT CHECK (manual BETWEEN 1 AND 3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE (rule_id, original_day),
  INDEX ix_due (state, due_at),
  CHECK ((rule_id IS NULL) = (original_day IS NULL)),
  CHECK (parent_id IS NULL OR (rule_id IS NULL AND goal_id IS NULL)),
  CHECK (fixed_end IS NULL OR (fixed_start IS NOT NULL AND fixed_end > fixed_start)),
  FOREIGN KEY (goal_id) REFERENCES goal(id),
  FOREIGN KEY (parent_id) REFERENCES task(id),
  FOREIGN KEY (rule_id) REFERENCES recurrence_rule(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE task_dependency (
  prior_id BIGINT NOT NULL,
  next_id BIGINT NOT NULL,
  PRIMARY KEY (prior_id, next_id),
  CHECK (prior_id <> next_id),
  FOREIGN KEY (prior_id) REFERENCES task(id),
  FOREIGN KEY (next_id) REFERENCES task(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE daily_plan (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  local_day DATE NOT NULL,
  revision INT UNSIGNED NOT NULL,
  is_current BOOLEAN NOT NULL CHECK (is_current IN (0,1)),
  current_day DATE GENERATED ALWAYS AS (IF(is_current,local_day,NULL)) STORED,
  UNIQUE (local_day, revision),
  UNIQUE (current_day)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE plan_item (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  plan_id BIGINT NOT NULL,
  task_id BIGINT NOT NULL,
  position_no INT UNSIGNED NOT NULL,
  start_at DATETIME(3),
  end_at DATETIME(3),
  estimated BOOLEAN NOT NULL DEFAULT FALSE CHECK (estimated IN (0,1)),
  UNIQUE (plan_id, position_no),
  CHECK (end_at IS NULL OR (start_at IS NOT NULL AND end_at > start_at)),
  FOREIGN KEY (plan_id) REFERENCES daily_plan(id),
  FOREIGN KEY (task_id) REFERENCES task(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE task_session (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  start_at DATETIME(3) NOT NULL,
  end_at DATETIME(3),
  running_id BIGINT GENERATED ALWAYS AS (IF(end_at IS NULL,task_id,NULL)) STORED,
  UNIQUE (running_id),
  INDEX ix_session (task_id, start_at),
  CHECK (end_at IS NULL OR end_at >= start_at),
  FOREIGN KEY (task_id) REFERENCES task(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE outcome (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  decision ENUM('partial','completed','cancelled','reopened') NOT NULL,
  note TEXT,
  decided_at DATETIME(3) NOT NULL,
  INDEX ix_history (task_id, decided_at),
  FOREIGN KEY (task_id) REFERENCES task(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE intervention (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_id BIGINT,
  kind VARCHAR(32) NOT NULL,
  status ENUM('queued','shown','suppressed','expired','withdrawn') NOT NULL,
  due_at DATETIME(3) NOT NULL,
  shown_at DATETIME(3),
  INDEX ix_dispatch (status, due_at),
  FOREIGN KEY (task_id) REFERENCES task(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE feedback (
  prompt_id BIGINT PRIMARY KEY,
  response ENUM('accept','edit','reject','dismiss','later','correct','smaller') NOT NULL,
  replied_at DATETIME(3) NOT NULL,
  FOREIGN KEY (prompt_id) REFERENCES intervention(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE task_app (
  task_id BIGINT NOT NULL,
  app_key VARBINARY(255) NOT NULL,
  PRIMARY KEY (task_id, app_key),
  FOREIGN KEY (task_id) REFERENCES task(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE activity_event (
  event_key BINARY(16) NOT NULL,
  local_day DATE NOT NULL,
  session_id BIGINT,
  app_key VARBINARY(255) NOT NULL,
  start_at DATETIME(3) NOT NULL,
  end_at DATETIME(3) NOT NULL,
  PRIMARY KEY (event_key, local_day),
  INDEX ix_retention (local_day, app_key),
  CHECK (end_at > start_at),
  FOREIGN KEY (session_id) REFERENCES task_session(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE daily_activity (
  local_day DATE NOT NULL,
  app_key VARBINARY(255) NOT NULL,
  active_ms INT UNSIGNED NOT NULL,
  PRIMARY KEY (local_day, app_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE schema_migration (
  version_no INT PRIMARY KEY,
  applied_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO schema_migration(version_no) VALUES (1);
