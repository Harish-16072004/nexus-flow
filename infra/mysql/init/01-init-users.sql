CREATE USER IF NOT EXISTS 'nexus_app'@'%' IDENTIFIED BY 'local_dev_pw';
GRANT ALL PRIVILEGES ON nexusflow.* TO 'nexus_app'@'%' WITH GRANT OPTION;

CREATE USER IF NOT EXISTS 'nexus_ai_ro'@'%' IDENTIFIED BY 'local_ro_pw';
FLUSH PRIVILEGES;
