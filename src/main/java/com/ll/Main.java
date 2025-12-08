package com.ll;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * SimpleDb 라이브러리 기능 시연 프로그램.
 *
 * <p>이 클래스는 SimpleDb의 주요 기능을 실제 사용 예제를 통해 보여줍니다:
 * <ul>
 *   <li>데이터베이스 연결 및 테이블 생성</li>
 *   <li>CRUD 작업 (Create, Read, Update, Delete)</li>
 *   <li>복잡한 쿼리 (JOIN, IN 절, 집계 함수)</li>
 *   <li>트랜잭션 관리</li>
 *   <li>객체 매핑 (ORM)</li>
 * </ul>
 */
public class Main {
    private static final String DB_HOST = "localhost";
    private static final String DB_USER = "root";
    private static final String DB_PASSWORD = "lldj123414";
    private static final String DB_NAME = "simpleDb__demo";

    public static void main(String[] args) {
        System.out.println("=".repeat(60));
        System.out.println("SimpleDb 라이브러리 데모 프로그램");
        System.out.println("=".repeat(60));
        System.out.println();

        // 먼저 데이터베이스가 존재하는지 확인하고 없으면 생성
        ensureDatabaseExists();

        // try-with-resources로 자동 close() 호출
        try (SimpleDb db = new SimpleDb(DB_HOST, DB_USER, DB_PASSWORD, DB_NAME)) {
            db.setDevMode(true);  // SQL 로그 활성화

            System.out.println("✓ 데이터베이스 연결 성공: " + DB_NAME + "@" + DB_HOST);
            System.out.println();

            // 1. 테이블 초기화
            initializeDatabase(db);

            // 2. CREATE - 데이터 삽입
            demonstrateInsert(db);

            // 3. READ - 데이터 조회
            demonstrateSelect(db);

            // 4. UPDATE - 데이터 수정
            demonstrateUpdate(db);

            // 5. DELETE - 데이터 삭제
            demonstrateDelete(db);

            // 6. 고급 쿼리
            demonstrateAdvancedQueries(db);

            // 7. 트랜잭션
            demonstrateTransaction(db);

            // 8. 객체 매핑 (ORM)
            demonstrateObjectMapping(db);

            System.out.println("\n" + "=".repeat(60));
            System.out.println("✅ 모든 데모가 성공적으로 완료되었습니다!");
            System.out.println("=".repeat(60));

        } catch (SimpleDbException.ConnectionException e) {
            System.err.println("\n❌ 데이터베이스 연결 실패!");
            System.err.println("다음 사항을 확인해주세요:");
            System.err.println("  1. MySQL 서버가 실행 중인가?");
            System.err.println("  2. 접속 정보가 올바른가? (host: " + DB_HOST + ", user: " + DB_USER + ")");
            System.err.println("  3. 비밀번호가 맞나?");
            System.err.println("\n상세 오류: " + e.getMessage());
        } catch (Exception e) {
            System.err.println("\n❌ 예상치 못한 오류 발생: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * 데이터베이스가 존재하는지 확인하고 없으면 생성
     */
    private static void ensureDatabaseExists() {
        System.out.println("► 데이터베이스 확인 중...");

        try (SimpleDb db = new SimpleDb(DB_HOST, DB_USER, DB_PASSWORD, "mysql")) {
            // 데이터베이스 존재 여부 확인
            Long exists = db.genSql()
                    .append("SELECT COUNT(*) FROM information_schema.SCHEMATA")
                    .append("WHERE SCHEMA_NAME = ?", DB_NAME)
                    .selectLong();

            if (exists == 0) {
                System.out.println("  - 데이터베이스가 없습니다. 생성 중...");
                db.run("CREATE DATABASE " + DB_NAME + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
                System.out.println("  ✓ 데이터베이스 '" + DB_NAME + "' 생성 완료");
            } else {
                System.out.println("  ✓ 데이터베이스 '" + DB_NAME + "' 존재 확인");
            }
        } catch (SimpleDbException.ConnectionException e) {
            System.err.println("\n❌ MySQL 연결 실패!");
            System.err.println("MySQL이 실행 중인지, 접속 정보가 올바른지 확인해주세요.");
            System.err.println("Host: " + DB_HOST + ", User: " + DB_USER);
            System.err.println("\n상세 오류: " + e.getMessage());
            System.exit(1);
        } catch (Exception e) {
            System.err.println("\n❌ 데이터베이스 확인 중 오류 발생: " + e.getMessage());
            System.exit(1);
        }
    }

    /**
     * 데이터베이스 및 테이블 초기화
     */
    private static void initializeDatabase(SimpleDb db) {
        printSection("1. 데이터베이스 초기화");

        // 기존 테이블 삭제
        db.run("DROP TABLE IF EXISTS article");

        // 새 테이블 생성
        db.run("""
                CREATE TABLE article (
                    id INT UNSIGNED NOT NULL AUTO_INCREMENT,
                    PRIMARY KEY(id),
                    createdDate DATETIME NOT NULL,
                    modifiedDate DATETIME NOT NULL,
                    title VARCHAR(200) NOT NULL,
                    body TEXT NOT NULL,
                    isBlind BIT(1) NOT NULL DEFAULT 0
                )
                """);

        System.out.println("✓ article 테이블이 생성되었습니다.");
    }

    /**
     * INSERT 작업 시연
     */
    private static void demonstrateInsert(SimpleDb db) {
        printSection("2. INSERT - 데이터 삽입");

        Sql sql = db.genSql();
        long newId = sql
                .append("INSERT INTO article")
                .append("SET createdDate = NOW()")
                .append(", modifiedDate = NOW()")
                .append(", title = ?", "SimpleDb 사용법")
                .append(", body = ?", "SimpleDb는 JDBC를 간편하게 사용할 수 있게 해주는 라이브러리입니다.")
                .append(", isBlind = ?", false)
                .insert();

        System.out.println("✓ 새 게시글이 생성되었습니다. ID: " + newId);

        // 여러 데이터 삽입
        String[] titles = {
                "Java 기초",
                "데이터베이스 설계",
                "웹 개발 입문",
                "알고리즘 공부",
                "디자인 패턴"
        };

        for (String title : titles) {
            db.genSql()
                    .append("INSERT INTO article")
                    .append("SET createdDate = NOW()")
                    .append(", modifiedDate = NOW()")
                    .append(", title = ?", title)
                    .append(", body = ?", title + "에 대한 내용입니다.")
                    .append(", isBlind = ?", false)
                    .insert();
        }

        System.out.println("✓ " + titles.length + "개의 추가 게시글이 생성되었습니다.");
    }

    /**
     * SELECT 작업 시연
     */
    private static void demonstrateSelect(SimpleDb db) {
        printSection("3. SELECT - 데이터 조회");

        // 전체 조회
        List<Map<String, Object>> allArticles = db.genSql()
                .append("SELECT * FROM article")
                .append("ORDER BY id ASC")
                .selectRows();

        System.out.println("✓ 총 " + allArticles.size() + "개의 게시글이 조회되었습니다.");

        // 단일 행 조회
        Map<String, Object> firstArticle = db.genSql()
                .append("SELECT * FROM article WHERE id = ?", 1)
                .selectRow();

        if (firstArticle != null) {
            System.out.println("✓ 첫 번째 게시글:");
            System.out.println("  - ID: " + firstArticle.get("id"));
            System.out.println("  - 제목: " + firstArticle.get("title"));
            System.out.println("  - 내용: " + firstArticle.get("body"));
        }

        // COUNT 쿼리
        Long totalCount = db.genSql()
                .append("SELECT COUNT(*) FROM article")
                .selectLong();

        System.out.println("✓ 총 게시글 수: " + totalCount);
    }

    /**
     * UPDATE 작업 시연
     */
    private static void demonstrateUpdate(SimpleDb db) {
        printSection("4. UPDATE - 데이터 수정");

        int updatedRows = db.genSql()
                .append("UPDATE article")
                .append("SET title = ?", "SimpleDb 완벽 가이드 (수정됨)")
                .append(", modifiedDate = NOW()")
                .append("WHERE id = ?", 1)
                .update();

        System.out.println("✓ " + updatedRows + "개의 게시글이 수정되었습니다.");

        // 수정 확인
        String updatedTitle = db.genSql()
                .append("SELECT title FROM article WHERE id = ?", 1)
                .selectString();

        System.out.println("✓ 수정된 제목: " + updatedTitle);
    }

    /**
     * DELETE 작업 시연
     */
    private static void demonstrateDelete(SimpleDb db) {
        printSection("5. DELETE - 데이터 삭제");

        // 삭제 전 개수 확인
        Long countBefore = db.genSql()
                .append("SELECT COUNT(*) FROM article")
                .selectLong();

        // 특정 게시글 삭제
        int deletedRows = db.genSql()
                .append("DELETE FROM article")
                .append("WHERE id = ?", 2)
                .delete();

        // 삭제 후 개수 확인
        Long countAfter = db.genSql()
                .append("SELECT COUNT(*) FROM article")
                .selectLong();

        System.out.println("✓ " + deletedRows + "개의 게시글이 삭제되었습니다.");
        System.out.println("✓ 삭제 전: " + countBefore + "개 → 삭제 후: " + countAfter + "개");
    }

    /**
     * 고급 쿼리 시연 (IN 절, LIKE 등)
     */
    private static void demonstrateAdvancedQueries(SimpleDb db) {
        printSection("6. 고급 쿼리");

        // IN 절 사용
        Long[] targetIds = {1L, 3L, 4L};
        List<Long> foundIds = db.genSql()
                .append("SELECT id FROM article")
                .appendIn("WHERE id IN (?)", targetIds)
                .append("ORDER BY id ASC")
                .selectLongs();

        System.out.println("✓ IN 절 쿼리 결과: " + foundIds);

        // LIKE 검색
        Long likeCount = db.genSql()
                .append("SELECT COUNT(*) FROM article")
                .append("WHERE title LIKE CONCAT('%', ?, '%')", "Java")
                .selectLong();

        System.out.println("✓ 'Java'를 포함하는 게시글 수: " + likeCount);

        // BETWEEN 사용
        Long betweenCount = db.genSql()
                .append("SELECT COUNT(*) FROM article")
                .append("WHERE id BETWEEN ? AND ?", 1, 5)
                .selectLong();

        System.out.println("✓ ID 1~5 범위의 게시글 수: " + betweenCount);
    }

    /**
     * 트랜잭션 시연
     */
    private static void demonstrateTransaction(SimpleDb db) {
        printSection("7. 트랜잭션");

        // 성공 케이스: 자동 커밋
        System.out.println("► 트랜잭션 성공 케이스:");
        Long countBefore = db.genSql()
                .append("SELECT COUNT(*) FROM article")
                .selectLong();

        db.executeInTransaction(() -> {
            db.run("INSERT INTO article SET createdDate = NOW(), modifiedDate = NOW(), " +
                    "title = ?, body = ?, isBlind = ?", "트랜잭션 테스트 1", "내용 1", false);
            db.run("INSERT INTO article SET createdDate = NOW(), modifiedDate = NOW(), " +
                    "title = ?, body = ?, isBlind = ?", "트랜잭션 테스트 2", "내용 2", false);
            System.out.println("  ✓ 2개의 게시글 삽입 성공");
        });

        Long countAfter = db.genSql()
                .append("SELECT COUNT(*) FROM article")
                .selectLong();

        System.out.println("  ✓ 트랜잭션 커밋 완료: " + countBefore + "개 → " + countAfter + "개");

        // 실패 케이스: 자동 롤백
        System.out.println("\n► 트랜잭션 실패 케이스 (자동 롤백):");
        Long countBeforeRollback = db.genSql()
                .append("SELECT COUNT(*) FROM article")
                .selectLong();

        try {
            db.executeInTransaction(() -> {
                db.run("INSERT INTO article SET createdDate = NOW(), modifiedDate = NOW(), " +
                        "title = ?, body = ?, isBlind = ?", "롤백 테스트", "내용", false);
                System.out.println("  ✓ 1개 게시글 삽입");

                // 의도적으로 예외 발생
                throw new RuntimeException("의도적인 예외 발생");
            });
        } catch (RuntimeException e) {
            System.out.println("  ✓ 예외 발생: " + e.getMessage());
        }

        Long countAfterRollback = db.genSql()
                .append("SELECT COUNT(*) FROM article")
                .selectLong();

        System.out.println("  ✓ 롤백 완료: " + countBeforeRollback + "개 = " + countAfterRollback + "개 (변화 없음)");
    }

    /**
     * 객체 매핑 (ORM) 시연
     */
    private static void demonstrateObjectMapping(SimpleDb db) {
        printSection("8. 객체 매핑 (ORM)");

        // Article 객체로 조회
        List<Article> articles = db.genSql()
                .append("SELECT * FROM article")
                .append("WHERE isBlind = ?", false)
                .append("ORDER BY id ASC")
                .append("LIMIT 3")
                .selectRows(Article.class);

        System.out.println("✓ " + articles.size() + "개의 Article 객체 조회:");
        for (Article article : articles) {
            System.out.println("  - [" + article.getId() + "] " + article.getTitle());
            System.out.println("    생성일: " + article.getCreatedDate());
            System.out.println("    공개 여부: " + (article.isVisible() ? "공개" : "비공개"));
        }

        // 단일 객체 조회
        Article singleArticle = db.genSql()
                .append("SELECT * FROM article WHERE id = ?", 1)
                .selectRow(Article.class);

        if (singleArticle != null) {
            System.out.println("\n✓ 단일 Article 객체:");
            System.out.println("  " + singleArticle.toString());
        }

        // Article 빌더 패턴 사용
        Article newArticle = Article.builder()
                .title("빌더 패턴으로 생성")
                .body("Lombok @Builder를 활용한 객체 생성")
                .isBlind(false)
                .createdDate(LocalDateTime.now())
                .modifiedDate(LocalDateTime.now())
                .build();

        System.out.println("\n✓ 빌더로 생성된 Article:");
        System.out.println("  " + newArticle.toString());
    }

    /**
     * 섹션 헤더 출력 유틸리티
     */
    private static void printSection(String title) {
        System.out.println("\n" + "─".repeat(60));
        System.out.println(title);
        System.out.println("─".repeat(60));
    }
}