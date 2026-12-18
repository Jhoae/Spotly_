-- Spotly owns its event database. The cluster administrator uses the container's local socket.
\getenv app_password POSTGRES_PASSWORD
CREATE ROLE spotly LOGIN PASSWORD :'app_password';
ALTER DATABASE :"DBNAME" OWNER TO spotly;
ALTER ROLE postgres PASSWORD NULL;

-- 공용 앱 테이블이 만들어지기 전에 별도 스키마에 관리자 권한으로 설치한다.
CREATE SCHEMA spotly_geo;
CREATE EXTENSION postgis WITH SCHEMA spotly_geo;
GRANT USAGE ON SCHEMA spotly_geo TO spotly;
ALTER DATABASE :"DBNAME" SET search_path TO public, spotly_geo;
