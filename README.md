# db-lab

DB·JPA 학습용 실습 리포. 학습 자료와 코드의 원천은 공부계획 리포의 `topics/` 아래 샘플 MD이고, 이 리포는 그 코드를 실제로 돌린 **실행 증거**다.

- DB: PostgreSQL 18 (Docker, 호스트 포트 15433)
- 로컬 전용 학습 계정: `lab` / `lab`

## 실행

```bash
docker compose up -d --wait
# Git Bash는 /sql 경로를 Windows 경로로 바꾸므로 MSYS_NO_PATHCONV=1 이 필요하다. PowerShell은 필요 없다.
MSYS_NO_PATHCONV=1 docker exec db-lab-pg psql -U lab -d lab -f /sql/02-seed.sql
# 끝낼 때는 -v 까지. postgres:18 이미지가 만든 익명 볼륨이 남지 않는다.
docker compose down -v
```

| 파일 | 샘플 |
|---|---|
| `sql/02-*.sql` | 02. 인덱스·실행계획 비교 |
| `jpa/` (Gradle, `./gradlew test`) | 04. JPA가 내보내는 SQL 세기 |
| `sql/06-*.sql` (dblink로 두 세션) | 06. lost update·직렬화 실패·데드락 재현 |
| `sql/07-seed.sql` + `jpa/` 의 `lab.jpa.cap` (`./gradlew test --tests 'lab.jpa.cap.*'`) | 07. 느린 목록 API 진단 |

## 동시성·Redis 실습 (`concurrency/`)

원천은 `topics/concurrency-redis/` 샘플 MD다. 인프라를 따로 띄운다(PostgreSQL 15434, Redis 16379, 앱 18080). 위의 compose와 서로 영향을 주지 않는다.

```bash
cd concurrency
docker compose up -d --wait
./gradlew test        # 방식별 정합성
./gradlew bootRun     # 다른 터미널에서: STRATEGY=naive ./k6/run.sh
docker compose down -v
```

| 파일 | 샘플 |
|---|---|
| `concurrency/` | 02. 쿠폰 발급 4방식을 k6로 비교 |
