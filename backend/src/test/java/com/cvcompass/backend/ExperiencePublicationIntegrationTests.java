package com.cvcompass.backend;

import static org.assertj.core.api.Assertions.*;

import com.cvcompass.backend.candidate.dto.Profile;
import com.cvcompass.backend.candidate.service.CandidateQueryService;
import com.cvcompass.backend.candidate.service.CandidateRevisionService;
import com.cvcompass.backend.candidate.service.CandidateService;
import com.cvcompass.backend.candidate.service.PublicationService;
import com.cvcompass.backend.ingestion.dto.OcrAttemptKey;
import com.cvcompass.backend.ingestion.dto.OcrClaimRequest;
import com.cvcompass.backend.ingestion.entity.CvDocument;
import com.cvcompass.backend.ingestion.entity.CvProcessingJob;
import com.cvcompass.backend.ingestion.enums.DocumentStatus;
import com.cvcompass.backend.ingestion.enums.JobStatus;
import com.cvcompass.backend.ingestion.repository.CvDocumentRepository;
import com.cvcompass.backend.ingestion.repository.CvProcessingJobRepository;
import com.cvcompass.backend.ingestion.service.OcrJobService;
import com.cvcompass.backend.mapping.api.CompletedMappings;
import com.cvcompass.backend.mapping.dto.ExperienceDefinition;
import com.cvcompass.backend.mapping.repository.CompletedMappingRepository;
import com.cvcompass.backend.mapping.repository.MappingRepository;
import com.cvcompass.backend.mapping.service.MappingDigests;
import com.cvcompass.backend.mapping.service.MappingService;
import com.cvcompass.backend.storage.FileStorageService;
import com.cvcompass.backend.storage.StorageKey;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(properties = {"cv.ocr.enabled=true", "cv.candidate.publication.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ExperiencePublicationIntegrationTests {
    @Autowired com.cvcompass.backend.ingestion.candidateapi.CandidateDocuments sources;
    @Autowired com.cvcompass.backend.candidate.config.PublicationProperties properties;

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {2, 3, 4})
    void importsAppendUnverifiedExperiencesAcrossDocumentsWithoutProposals(int schema)
            throws Exception {
        var first = imported();
        publish(first, raw(), schema);
        var before = profile(first);
        assertThat(before.experiences()).hasSize(1);
        assertThat(before.experiences().getFirst().state()).isEqualTo("UNVERIFIED");
        assertThat(before.experiences().getFirst().origin()).isEqualTo("MAPPING");
        var second = imported();
        attach(second, before.id());
        long result = publish(second, raw(), schema);
        var after = profile(first);
        assertThat(after.experiences())
                .hasSize(2)
                .allSatisfy(
                        row -> {
                            assertThat(row.state()).isEqualTo("UNVERIFIED");
                            assertThat(row.origin()).isEqualTo("MAPPING");
                        });
        assertThat(after.experiences())
                .extracting(e -> e.documentId())
                .containsExactlyInAnyOrder(first.getId(), second.getId());
        assertThat(queries.proposals(after.id(), null, 100)).isEmpty();
        assertThat(ledger(result)).isEqualTo("PUBLISHED");
        var newest =
                after.experiences().stream()
                        .filter(e -> second.getId().equals(e.documentId()))
                        .findFirst()
                        .orElseThrow();
        assertThat(after.experienceGroups()).hasSize(1);
        assertThat(after.experienceGroups().getFirst().representativeId()).isEqualTo(newest.id());
        assertThat(after.experienceGroups().getFirst().sources()).hasSize(2);
        assertThat(after.experienceGroups().getFirst().sources())
                .extracting(source -> source.experienceId())
                .containsExactlyInAnyOrder(before.experiences().getFirst().id(), newest.id());
        assertThat(after.experienceSummary().totalMonths())
                .isEqualTo(before.experienceSummary().totalMonths());
        assertThat(after.experienceSummary().countedIds()).containsExactly(newest.id());
        var confirmed =
                candidates.editExperience(
                        after.id(),
                        after.version(),
                        before.experiences().getFirst().id(),
                        null,
                        "CONFIRM",
                        "synthetic-reviewer");
        assertThat(confirmed.experiences()).hasSize(2);
        assertThat(confirmed.experienceGroups().getFirst().representativeId())
                .isEqualTo(before.experiences().getFirst().id());
        assertThat(confirmed.experienceGroups().getFirst().sources()).hasSize(2);
        assertThat(confirmed.experienceSummary().countedIds())
                .containsExactly(before.experiences().getFirst().id());
        assertThat(confirmed.experienceSummary().totalMonths())
                .isEqualTo(before.experienceSummary().totalMonths());
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {2, 3, 4})
    void uploadOfAnotherDocumentCreatesOnlyOneOpenProposalAcrossRemaps(int schema)
            throws Exception {
        var first = imported();
        publish(first, raw(), schema);
        var before = profile(first);
        var second = document();
        attach(second, before.id());
        String different = raw().replace("2018", "2019");
        publish(second, different, schema);
        var after = profile(first);
        var proposals = queries.proposals(after.id(), null, 100);
        assertThat(proposals)
                .singleElement()
                .satisfies(p -> assertThat(p.kind()).isEqualTo("EXPERIENCE"));
        assertThat(after.experiences()).isEqualTo(before.experiences());
        long version = after.version();
        var history = revisions.history(after.id(), null, 100);
        publish(second, different.replace("Northstar Devices", " NORTHSTAR   Devices "), schema);
        assertThat(queries.proposals(after.id(), null, 100)).isEqualTo(proposals);
        assertThat(profile(first).version()).isEqualTo(version);
        assertThat(revisions.history(after.id(), null, 100)).isEqualTo(history);
        publish(second, raw(), schema);
        assertThat(queries.proposals(after.id(), null, 100)).isEqualTo(proposals);
        assertThat(profile(first).version()).isEqualTo(version);
    }

    @ParameterizedTest
    @CsvSource({
        "true,CONFIRM",
        "false,CONFIRM",
        "true,SAVE",
        "false,SAVE",
        "true,NORMALIZE",
        "false,NORMALIZE"
    })
    void hrRowsSurviveRemapsAndDirectReplacesOnlyUnprotectedRows(boolean imported, String operation)
            throws Exception {
        var doc = imported ? imported() : document();
        publish(doc, raw(), 2);
        var initial = profile(doc);
        var row = initial.experiences().getFirst();
        if (operation.equals("NORMALIZE")) {
            jdbc.update(
                    "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"NORMALIZATION_ORIGIN\"='USER' WHERE \"ID\"=?",
                    row.id());
        } else {
            candidates.editExperience(
                    initial.id(),
                    initial.version(),
                    row.id(),
                    operation.equals("SAVE") ? row.data() : null,
                    operation,
                    "synthetic-reviewer");
        }
        var protectedRow = profile(doc).experiences().getFirst();
        var stored =
                jdbc.queryForMap(
                        "SELECT * FROM \"CANDIDATE\".\"EXPERIENCES\" WHERE \"ID\"=?", row.id());
        long version = profile(doc).version();
        publish(doc, raw(), 2);
        assertThat(profile(doc).experiences()).containsExactly(protectedRow);
        assertThat(profile(doc).version()).isEqualTo(version);
        assertThat(queries.proposals(initial.id(), null, 100)).isEmpty();
        String different = raw().replace("2018", "2019");
        publish(doc, different, 2);
        var after = profile(doc);
        assertThat(after.experiences()).contains(protectedRow);
        assertThat(
                        jdbc.queryForMap(
                                "SELECT * FROM \"CANDIDATE\".\"EXPERIENCES\" WHERE \"ID\"=?",
                                row.id()))
                .isEqualTo(stored);
        if (imported) {
            assertThat(after.experiences()).hasSize(2);
            assertThat(queries.proposals(initial.id(), null, 100)).isEmpty();
            var newRow =
                    after.experiences().stream()
                            .filter(e -> !e.id().equals(row.id()))
                            .findFirst()
                            .orElseThrow();
            assertThat(newRow.state()).isEqualTo("UNVERIFIED");
            publish(doc, different, 2);
            assertThat(profile(doc).experiences()).hasSize(2).contains(protectedRow);
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT \"DELETED\" FROM \"CANDIDATE\".\"EXPERIENCES\" WHERE \"ID\"=?",
                                    Boolean.class,
                                    newRow.id()))
                    .isTrue();
        } else {
            var proposals = queries.proposals(initial.id(), null, 100);
            assertThat(proposals).hasSize(1);
            long proposedVersion = after.version();
            publish(doc, different, 2);
            assertThat(queries.proposals(initial.id(), null, 100)).isEqualTo(proposals);
            assertThat(profile(doc).version()).isEqualTo(proposedVersion);
        }
    }

    @ParameterizedTest
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void hrTombstonesSuppressSameAndOtherDocumentWithoutRevisionOrProposal(
            boolean imported, boolean sameDocument) throws Exception {
        var first = imported ? imported() : document();
        publish(first, raw(), 2);
        var initial = profile(first);
        var row = initial.experiences().getFirst();
        candidates.editExperience(
                initial.id(), initial.version(), row.id(), null, "DELETE", "synthetic-reviewer");
        var target = sameDocument ? first : imported ? imported() : document();
        if (!sameDocument) attach(target, initial.id());
        long version = profile(first).version();
        var logger =
                (ch.qos.logback.classic.Logger)
                        org.slf4j.LoggerFactory.getLogger("com.cvcompass.events");
        var appender =
                new ch.qos.logback.core.read.ListAppender<
                        ch.qos.logback.classic.spi.ILoggingEvent>() {
                    @Override
                    protected void append(ch.qos.logback.classic.spi.ILoggingEvent event) {
                        event.prepareForDeferredProcessing();
                        super.append(event);
                    }
                };
        appender.start();
        logger.addAppender(appender);
        try {
            long result = publish(target, raw(), 2);
            var logs =
                    appender.list.stream()
                            .filter(
                                    e ->
                                            "SUPPRESSED_DELETED"
                                                    .equals(e.getMDCPropertyMap().get("errorCode")))
                            .toList();
            assertThat(logs)
                    .singleElement()
                    .satisfies(
                            e -> {
                                assertThat(e.getLevel())
                                        .isEqualTo(ch.qos.logback.classic.Level.INFO);
                                assertThat(e.getMDCPropertyMap())
                                        .containsEntry("count", "1")
                                        .containsEntry("documentId", target.getId().toString())
                                        .containsEntry(
                                                "jobId",
                                                jdbc.queryForObject(
                                                                "SELECT \"JOB_ID\" FROM \"MAPPING\".\"RESULTS\" WHERE \"ID\"=?",
                                                                Long.class,
                                                                result)
                                                        .toString());
                                assertThat(e.getMDCPropertyMap().keySet())
                                        .isSubsetOf(
                                                "event",
                                                "errorCode",
                                                "documentId",
                                                "jobId",
                                                "count",
                                                "correlationId");
                            });
            assertThat(profile(first).experiences()).isEmpty();
            assertThat(profile(first).version()).isEqualTo(version);
            assertThat(queries.proposals(initial.id(), null, 100)).isEmpty();
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void systemSupersessionIsNotAnHrTombstone() throws Exception {
        var doc = imported();
        publish(doc, raw(), 2);
        var original = profile(doc).experiences().getFirst();
        publish(doc, raw(), 2);
        var after = profile(doc);
        assertThat(after.experiences()).hasSize(1);
        assertThat(after.experiences().getFirst().id()).isNotEqualTo(original.id());
        assertThat(after.experiences().getFirst().state()).isEqualTo("UNVERIFIED");
        assertThat(queries.proposals(after.id(), null, 100)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"true,SAVE", "false,SAVE", "true,DATES", "false,DATES"})
    void editedRowsAreNotReinsertedOrReproposedOnRepublishOfSameDocument(
            boolean imported, String change) throws Exception {
        var doc = imported ? imported() : document();
        publish(doc, raw(), 2);
        var initial = profile(doc);
        var row = initial.experiences().getFirst();
        if (change.equals("SAVE")) {
            var data = row.data().deepCopy();
            ((ObjectNode) data.path("company")).put("raw", "Synthetic Renamed Company");
            ((ObjectNode) data.path("title")).put("raw", "Synthetic Renamed Title");
            candidates.editExperience(
                    initial.id(), initial.version(), row.id(), data, "SAVE", "synthetic-reviewer");
        } else {
            jdbc.update(
                    "UPDATE \"CANDIDATE\".\"EXPERIENCES\" SET \"START_DATE\"=DATE '2017-03-01',\"END_DATE\"=DATE '2020-05-01',\"NORMALIZATION_ORIGIN\"='USER' WHERE \"ID\"=?",
                    row.id());
        }
        var edited = profile(doc);
        publish(doc, raw(), 2);
        assertThat(profile(doc).experiences()).containsExactly(edited.experiences().getFirst());
        int expected = imported ? 0 : 1;
        // DIRECT never re-adds handled originals; REVIEW proposes the original exactly once.
        assertThat(queries.proposals(initial.id(), null, 100))
                .hasSize(expected)
                .allSatisfy(p -> assertThat(p.kind()).isEqualTo("EXPERIENCE"));
        long afterFirst = profile(doc).version();
        if (imported) assertThat(afterFirst).isEqualTo(edited.version());
        publish(doc, raw(), 2);
        assertThat(profile(doc).experiences()).containsExactly(edited.experiences().getFirst());
        assertThat(profile(doc).version()).isEqualTo(afterFirst);
        assertThat(queries.proposals(initial.id(), null, 100)).hasSize(expected);
        // A deleted row must not come back in either mode.
        candidates.editExperience(
                initial.id(), afterFirst, row.id(), null, "DELETE", "synthetic-reviewer");
        long version = profile(doc).version();
        publish(doc, raw(), 2);
        assertThat(profile(doc).experiences()).isEmpty();
        assertThat(profile(doc).version()).isEqualTo(version);
        assertThat(queries.proposals(initial.id(), null, 100)).hasSize(expected);
    }

    @Test
    void directPublishWithEveryItemBlockedStillRecordsPublishedWithoutRevision() throws Exception {
        var doc = imported();
        publish(doc, raw(), 2);
        var initial = profile(doc);
        var row = initial.experiences().getFirst();
        candidates.editExperience(
                initial.id(), initial.version(), row.id(), null, "CONFIRM", "synthetic-reviewer");
        long version = profile(doc).version();
        long result = publish(doc, raw(), 2);
        assertThat(ledger(result)).isEqualTo("PUBLISHED");
        assertThat(profile(doc).version()).isEqualTo(version);
        assertThat(queries.proposals(initial.id(), null, 100)).isEmpty();
    }

    @Test
    void reviewProposesOnlyOnceForTwoItemsWithTheSameKeyInOneBody() throws Exception {
        var first = imported();
        publish(first, raw(), 2);
        var before = profile(first);
        var second = document();
        attach(second, before.id());
        String block =
                "Employer: Orbit Labs\nTitle: Data Engineer\nDates: 2012 - 2014\nPartner: Synthetic Client";
        publish(second, "WORK EXPERIENCE\n" + block + "\n\n" + block, 2);
        assertThat(queries.proposals(before.id(), null, 100)).hasSize(1);
        assertThat(profile(first).experiences()).hasSize(1);
    }

    @Test
    void importReviewOverrideTakesEffect() throws Exception {
        var policy = properties.getPolicy().getImport();
        properties
                .getPolicy()
                .setImport(
                        com.cvcompass.backend.candidate.config.PublicationProperties.Policy.REVIEW);
        try {
            var first = imported();
            publish(first, raw(), 2);
            var before = profile(first);
            var second = imported();
            attach(second, before.id());
            long result = publish(second, raw().replace("2018", "2019"), 2);
            assertThat(profile(first).experiences()).isEqualTo(before.experiences());
            assertThat(queries.proposals(before.id(), null, 100))
                    .singleElement()
                    .satisfies(p -> assertThat(p.kind()).isEqualTo("EXPERIENCE"));
            assertThat(ledger(result)).isEqualTo("PROPOSED");
        } finally {
            properties.getPolicy().setImport(policy);
        }
    }

    @Test
    void sourceDistinguishesBatchDiskAndSingleUpload() {
        assertThat(sources.source(imported().getId()))
                .isEqualTo(com.cvcompass.backend.ingestion.candidateapi.DocumentSource.IMPORT);
        var single = document();
        assertThat(sources.source(single.getId()))
                .isEqualTo(com.cvcompass.backend.ingestion.candidateapi.DocumentSource.UPLOAD);
        jdbc.update(
                """
                INSERT INTO "INGESTION"."DISK_IMPORT_FILES"
                  ("SOURCE_KEY","FILE_NAME","SHA256","SIZE_BYTES","MODIFIED","FILE_KEY","STATE",
                   "NEXT_ATTEMPT_AT","NEXT_MOVE_AT","TARGET_NAME","DOCUMENT_ID")
                VALUES (?, 'synthetic.pdf', ?, 1, 'synthetic', 'synthetic', 'PROCESSED',
                   CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ?, ?)
                """,
                "a".repeat(64),
                "b".repeat(64),
                UUID.randomUUID().toString(),
                single.getId());
        assertThat(sources.source(single.getId()))
                .isEqualTo(com.cvcompass.backend.ingestion.candidateapi.DocumentSource.IMPORT);
    }

    // ---- P-V3 extended publication (envelope 4); synthetic data only ----

    private java.util.function.BiConsumer<ObjectNode, ObjectNode> extendedFactory;
    private java.util.function.BiConsumer<ObjectNode, ObjectNode> templateFactory;

    @AfterEach
    void resetExtended() {
        extendedFactory = null;
        templateFactory = null;
    }

    private long publishExtended(CvDocument doc, String raw, Extended fill) throws Exception {
        extendedFactory = (body, extended) -> fill.fill(body, extended);
        return publish(doc, raw, 4);
    }

    @FunctionalInterface
    private interface Extended {
        void fill(ObjectNode body, ObjectNode extended);
    }

    private static ObjectNode evidence(ObjectNode body, String text) {
        return new ObjectMapper()
                .createObjectNode()
                .put("extractionId", body.path("extractionId").asLong())
                .put("page", 1)
                .put("start", 0)
                .put("end", text.length())
                .put("text", text);
    }

    private ObjectNode named(
            ObjectNode body,
            tools.jackson.databind.node.ArrayNode parent,
            String field,
            String name) {
        var item = parent.addObject().put(field, name);
        item.putObject("evidence").set(field, evidence(body, name));
        return item;
    }

    /** Standard content: one skill, one product on the first position, education, language, cert. */
    private Extended content(String skill, String product) {
        return (body, extended) -> {
            named(body, extended.withArray("skills"), "name", skill);
            var p = extended.withArray("products").addObject();
            p.put("experienceLocalId", body.path("experiences").get(0).path("localId").asString());
            p.put("name", product).putNull("client").put("domainCode", "BANKING");
            p.putNull("domainOtherLabel");
            p.putObject("evidence").set("name", evidence(body, product));
            var school = extended.withArray("education").addObject();
            school.put("school", "Đại học Thử Nghiệm").put("degree", "Cử nhân");
            school.putObject("start").put("year", 2012).put("precision", "YEAR");
            school.putObject("end").put("year", 2016).put("precision", "YEAR");
            school.putObject("evidence").set("school", evidence(body, "Đại học Thử Nghiệm"));
            var language = extended.withArray("languages").addObject();
            language.put("language", "Tiếng Anh").put("level", "B2");
            language.putObject("evidence").set("language", evidence(body, "Tiếng Anh"));
            var cert = named(body, extended.withArray("certificates"), "name", "Chứng chỉ Giả Lập");
            cert.put("year", 2020);
        };
    }

    private List<Map<String, Object>> rows(String table, long candidate) {
        return jdbc.queryForList(
                "SELECT * FROM \"CANDIDATE\".\""
                        + table
                        + "\" WHERE \"CANDIDATE_ID\"=? ORDER BY \"ID\"",
                candidate);
    }

    @Test
    void importedDocumentsInsertExtendedRowsDirectlyAndFollowPositions() throws Exception {
        var first = imported();
        long result = publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        var profile = profile(first);
        long candidate = profile.id();
        assertThat(ledger(result)).isEqualTo("PUBLISHED");
        assertThat(rows("SKILLS", candidate))
                .singleElement()
                .satisfies(
                        row -> {
                            assertThat(row.get("STATE")).isEqualTo("UNVERIFIED");
                            assertThat(row.get("ORIGIN")).isEqualTo("MAPPING");
                            assertThat(row.get("DOCUMENT_ID")).isEqualTo(first.getId());
                            assertThat(row.get("RESULT_ID")).isEqualTo(result);
                            assertThat(row.get("NAME_FOLDED")).isEqualTo("kotlin");
                            assertThat(row.get("EVIDENCE").toString()).contains("Kotlin");
                        });
        assertThat(rows("EDUCATIONS", candidate))
                .singleElement()
                .satisfies(
                        row -> {
                            assertThat(row.get("DEGREE_LEVEL")).isEqualTo("BACHELOR");
                            assertThat(row.get("SCHOOL_FOLDED")).isEqualTo("dai hoc thu nghiem");
                            assertThat(row.get("START_PRECISION")).isEqualTo("YEAR");
                        });
        assertThat(rows("LANGUAGES", candidate).getFirst())
                .containsEntry("LANGUAGE_CODE", "en")
                .containsEntry("LANGUAGE_KEY", "en");
        assertThat(rows("CERTIFICATES", candidate).getFirst()).containsEntry("YEAR", 2020);
        var position = profile.experiences().getFirst().id();
        assertThat(rows("EXPERIENCE_PRODUCTS", candidate))
                .singleElement()
                .satisfies(
                        row -> {
                            assertThat(row.get("EXPERIENCE_ID")).isEqualTo(position);
                            assertThat(row.get("DOMAIN_CODE")).isEqualTo("BANKING");
                        });
        assertThat(profile.extended().products()).hasSize(1);
        assertThat(revisions.history(candidate, null, 100)).isNotEmpty();
        assertThat(queries.proposals(candidate, null, 100)).isEmpty();
        var skillIds = rows("SKILLS", candidate).stream().map(r -> r.get("ID")).toList();
        // Republishing the same document replaces the system rows and moves products with them.
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        var again = profile(first);
        assertThat(again.extended().skills()).hasSize(1);
        // Republish always supersedes the document's system rows and inserts new ones.
        assertThat(rows("SKILLS", candidate)).hasSize(2);
        assertThat(rows("SKILLS", candidate).get(0)).containsEntry("DELETED", true);
        assertThat(rows("SKILLS", candidate).get(1).get("ID")).isNotIn(skillIds);
        assertThat(again.extended().products()).hasSize(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM \"CANDIDATE\".\"EXPERIENCE_PRODUCTS\" WHERE \"EXPERIENCE_ID\"=? AND NOT \"DELETED\"",
                                Integer.class,
                                position))
                .isZero();
    }

    @Test
    void envelopeFivePublishesLikeEnvelopeFourAndWritesNoTemplateRows() throws Exception {
        var four = imported();
        var five = imported();
        publishExtended(four, raw(), content("Kotlin", "Ví Mây"));
        extendedFactory = (body, extended) -> content("Kotlin", "Ví Mây").fill(body, extended);
        long result = publish(five, raw(), 5);
        assertThat(ledger(result)).isEqualTo("PUBLISHED");
        long a = profile(four).id();
        long b = profile(five).id();
        for (String table :
                List.of(
                        "SKILLS",
                        "EDUCATIONS",
                        "LANGUAGES",
                        "CERTIFICATES",
                        "EXPERIENCE_PRODUCTS")) {
            assertThat(shape(rows(table, a))).as(table).isEqualTo(shape(rows(table, b)));
        }
        assertThat(profile(four).experiences()).hasSameSizeAs(profile(five).experiences());
        for (String table : List.of("REFERENCES", "ACHIEVEMENTS", "SALARIES", "LINKS"))
            assertThat(rows(table, b)).as(table).isEmpty();
    }

    // ---- TF-11a template publication (envelope 5); synthetic data only ----

    private void template(ObjectNode body, ObjectNode t, String link, String salary, String ref) {
        t.set("objective", new ObjectMapper().createObjectNode().put("value", "Muc tieu thu"));
        ((ObjectNode) t.get("objective")).putArray("evidence").add(evidence(body, "Muc tieu thu"));
        var hometown = t.putObject("hometown").put("value", "Nghệ An");
        hometown.set("evidence", evidence(body, "Nghệ An"));
        t.set("referencesOnRequest", evidence(body, "Co the cung cap"));
        var r = t.withArray("references").addObject().put("name", ref);
        r.put("relation", "Quản lý trực tiếp").put("email", "ref@example.test");
        r.putObject("evidence").set("name", evidence(body, ref));
        r.set("span", evidence(body, ref));
        var a = t.withArray("achievements").addObject().put("kind", "TRAINING");
        a.put("name", "Khoa Gia Lap").put("organization", "Vien X").put("year", 2021);
        a.putObject("evidence").set("name", evidence(body, "Khoa Gia Lap"));
        var s = t.putObject("salary").putObject("current").put("value", salary);
        s.set("evidence", evidence(body, salary));
        var l = t.withArray("links").addObject().put("url", link).put("source", "TEXT");
        l.set("evidence", evidence(body, link));
        t.withArray("links").addObject().put("url", "http://").put("source", "TEXT");
    }

    private long publishTemplate(CvDocument doc, String link, String salary, String ref)
            throws Exception {
        templateFactory = (body, t) -> template(body, t, link, salary, ref);
        return publish(doc, raw(), 5);
    }

    @Test
    void templateImportWritesAllFourTablesAndBasicFields() throws Exception {
        var doc = imported();
        long result = publishTemplate(doc, "github.com/abc", "15 triệu + thưởng", "Nguyen Thu");
        long c = profile(doc).id();
        assertThat(ledger(result)).isEqualTo("PUBLISHED");
        assertThat(active("REFERENCES", c))
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.get("RELATION_CODE")).isEqualTo("DIRECT_MANAGER");
                            assertThat(r.get("NAME_FOLDED")).isEqualTo("nguyen thu");
                        });
        assertThat(active("ACHIEVEMENTS", c))
                .singleElement()
                .satisfies(r -> assertThat(r.get("KIND")).isEqualTo("TRAINING"));
        assertThat(active("SALARIES", c))
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.get("KIND")).isEqualTo("CURRENT");
                            assertThat(r.get("CURRENCY")).isEqualTo("VND");
                        });
        assertThat(active("LINKS", c))
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.get("URL_NORMALIZED")).isEqualTo("https://github.com/abc");
                            assertThat(r.get("KIND")).isEqualTo("GITHUB");
                        });
        var basic = profile(doc).basic();
        assertThat(basic.path("objective").asString()).isEqualTo("Muc tieu thu");
        assertThat(basic.path("hometown").asString()).isEqualTo("Nghệ An");
        assertThat(
                        jdbc.queryForMap(
                                "SELECT \"HOMETOWN_PROVINCE\" h,\"REFERENCES_ON_REQUEST\" r FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?",
                                c))
                .containsEntry("h", "Nghệ An")
                .containsEntry("r", true);
        var codes =
                jdbc.queryForList(
                        "SELECT i->>'code' FROM \"CANDIDATE\".\"PROFILES\", jsonb_array_elements(\"EXTENSIONS\"->'mapping'->'issues') i WHERE \"CANDIDATE_ID\"=?",
                        String.class,
                        c);
        assertThat(codes).contains("SALARY_UNPARSED", "LINK_INVALID");
    }

    @Test
    void profileReadExposesPublishedTemplate() throws Exception {
        var doc = imported();
        publishTemplate(doc, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        var template = queries.detail(profile(doc).id()).template();
        assertThat(template.links()).hasSize(1);
        assertThat(template.references()).hasSize(1);
        assertThat(template.salaries().current().values()).containsEntry("normalized", true);
        assertThat(template.salaries().expected()).isNull();
    }

    @Test
    void templateRepublishSupersedesProtectsHrRowsAndKeepsTombstones() throws Exception {
        var doc = imported();
        publishTemplate(doc, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        long c = profile(doc).id();
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"LINKS\" SET \"STATE\"='CONFIRMED' WHERE \"CANDIDATE_ID\"=?",
                c);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"REFERENCES\" SET \"DELETED\"=true,\"STATE\"='EDITED',\"ORIGIN\"='USER' WHERE \"CANDIDATE_ID\"=?",
                c);
        publishTemplate(doc, "github.com/abc", "20 triệu/tháng", "Nguyen  Thu");
        assertThat(active("LINKS", c))
                .singleElement()
                .satisfies(r -> assertThat(r.get("STATE")).isEqualTo("CONFIRMED"));
        assertThat(active("REFERENCES", c)).isEmpty();
        assertThat(active("SALARIES", c))
                .singleElement()
                .satisfies(r -> assertThat(r.get("MIN_AMOUNT").toString()).startsWith("20000000"));
        assertThat(rows("SALARIES", c)).hasSize(2);
    }

    @Test
    void templateUploadProposesNewSectionsAndAcceptWritesRows() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long c = profile(first).id();
        var second = document();
        attach(second, c);
        publishTemplate(second, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        assertThat(rows("LINKS", c)).isEmpty();
        var proposals =
                queries.proposals(c, null, 100).stream()
                        .filter(p -> p.kind().equals("EXTENDED"))
                        .toList();
        assertThat(proposals)
                .extracting(p -> p.data().path("section").asString())
                .contains("references", "achievements", "salaries", "links");
        publishTemplate(second, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        assertThat(queries.proposals(c, null, 100)).hasSameSizeAs(queries.proposals(c, null, 100));
        for (var p : proposals) decide(c, p.id(), "ACCEPT", null);
        assertThat(active("LINKS", c)).hasSize(1);
        assertThat(active("SALARIES", c)).hasSize(1);
        assertThat(active("REFERENCES", c)).hasSize(1);
        assertThat(active("ACHIEVEMENTS", c)).hasSize(1);
    }

    private ObjectNode personalProposal(long c) {
        return (ObjectNode)
                queries.proposals(c, null, 100).stream()
                        .filter(p -> p.kind().equals("PERSONAL_INFO"))
                        .findFirst()
                        .orElseThrow()
                        .data();
    }

    private boolean flag(long c) {
        return jdbc.queryForObject(
                "SELECT \"REFERENCES_ON_REQUEST\" FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?",
                Boolean.class,
                c);
    }

    @Test
    void directImportRecordsReferencesOnRequestMetadata() throws Exception {
        var doc = imported();
        publishTemplate(doc, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        long c = profile(doc).id();
        assertThat(flag(c)).isTrue();
        assertThat(
                        profile(doc)
                                .extensions()
                                .path("personalInfo")
                                .path("fields")
                                .path("referencesOnRequest")
                                .path("evidence"))
                .hasSize(1);
    }

    @Test
    void reviewProposesPersonalWithFlagOnceAndAcceptOrRejectDecides() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long c = profile(first).id();
        var second = document();
        attach(second, c);
        publishTemplate(second, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        long before = queries.proposals(c, null, 100).size();
        publishTemplate(second, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        assertThat(queries.proposals(c, null, 100)).hasSize((int) before);
        assertThat(flag(c)).isFalse();
        assertThat(personalProposal(c).path("referencesOnRequest").asBoolean()).isTrue();
        var proposal =
                queries.proposals(c, null, 100).stream()
                        .filter(p -> p.kind().equals("PERSONAL_INFO"))
                        .findFirst()
                        .orElseThrow();
        // REJECT first on a copy of the scenario is covered below; here ACCEPT.
        decide(c, proposal.id(), "ACCEPT", null);
        assertThat(flag(c)).isTrue();
        var detail = queries.detail(c);
        assertThat(detail.basic().path("hometown").asString()).isEqualTo("Nghệ An");
        assertThat(
                        detail.extensions()
                                .path("personalInfo")
                                .path("fields")
                                .has("referencesOnRequest"))
                .isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"HOMETOWN_PROVINCE\" FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                c))
                .isEqualTo("Nghệ An");
    }

    @Test
    void rejectingPersonalAndNewSectionProposalsWritesNothing() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long c = profile(first).id();
        var second = document();
        attach(second, c);
        publishTemplate(second, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        for (var p : queries.proposals(c, null, 100))
            if (!p.kind().equals("EXPERIENCE")) decide(c, p.id(), "REJECT", null);
        assertThat(flag(c)).isFalse();
        for (String table : List.of("REFERENCES", "ACHIEVEMENTS", "SALARIES", "LINKS"))
            assertThat(rows(table, c)).as(table).isEmpty();
    }

    @Test
    void liveHrRowsAreNotOverwrittenAndEnvelopeFourLeavesTemplateRowsAlone() throws Exception {
        var doc = imported();
        publishTemplate(doc, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        long c = profile(doc).id();
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"LINKS\" SET \"STATE\"='EDITED',\"ORIGIN\"='USER',\"SOURCE\"=NULL WHERE \"CANDIDATE_ID\"=?",
                c);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"SALARIES\" SET \"STATE\"='EDITED',\"ORIGIN\"='USER' WHERE \"CANDIDATE_ID\"=?",
                c);
        publishTemplate(doc, "github.com/abc", "99 triệu/tháng", "Nguyen Thu");
        assertThat(active("LINKS", c))
                .singleElement()
                .satisfies(r -> assertThat(r.get("ORIGIN")).isEqualTo("USER"));
        assertThat(active("SALARIES", c))
                .singleElement()
                .satisfies(r -> assertThat(r.get("RAW")).isEqualTo("15 triệu/tháng"));
        var before = rows("REFERENCES", c).size();
        publishExtended(doc, raw(), content("Kotlin", "Ví Mây"));
        for (String table : List.of("REFERENCES", "ACHIEVEMENTS", "SALARIES", "LINKS"))
            assertThat(active(table, c)).as(table).isNotEmpty();
        assertThat(rows("REFERENCES", c)).hasSize(before);
    }

    @Test
    void basicEditIgnoresDerivedProvinceKeysAndNeverStoresThem() throws Exception {
        var doc = imported();
        publishTemplate(doc, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        long c = profile(doc).id();
        var edit = new ObjectMapper().createObjectNode().put("hometown", "Hà Nội");
        edit.put("hometownProvince", "Forged").put("locationProvince", "Forged");
        var after = candidates.basic(c, profile(doc).version(), edit, false, "hr");
        assertThat(after.basic().path("hometownProvince").asString()).isEqualTo("Hà Nội");
        var stored =
                jdbc.queryForObject(
                        "SELECT \"BASIC\"::text FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?",
                        String.class,
                        c);
        assertThat(stored).doesNotContain("hometownProvince").doesNotContain("locationProvince");
    }

    @Test
    void hrBasicEditRecomputesHometownProvinceAndEditsObjective() throws Exception {
        var doc = imported();
        publishTemplate(doc, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        long c = profile(doc).id();
        var edit = new ObjectMapper().createObjectNode().put("hometown", "Hà Nội");
        edit.put("objective", "Muc tieu moi");
        var after = candidates.basic(c, profile(doc).version(), edit, false, "hr");
        assertThat(after.basic().path("objective").asString()).isEqualTo("Muc tieu moi");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"HOMETOWN_PROVINCE\" FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                c))
                .isEqualTo("Hà Nội");
    }

    @Test
    void emptyTemplateListsSupersedeOldMappingRowsOfTheSameDocument() throws Exception {
        var doc = imported();
        publishTemplate(doc, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        long c = profile(doc).id();
        templateFactory = null;
        publish(doc, raw(), 5);
        for (String table : List.of("REFERENCES", "ACHIEVEMENTS", "SALARIES", "LINKS"))
            assertThat(active(table, c)).as(table).isEmpty();
    }

    private void withoutFlag(CvDocument doc) throws Exception {
        templateFactory =
                (body, t) -> {
                    template(body, t, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
                    t.putNull("referencesOnRequest");
                };
        publish(doc, raw(), 5);
    }

    @Test
    void openPersonalProposalGainsTheFlagInsteadOfANewProposalAndEditCanDropIt() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long c = profile(first).id();
        var second = document();
        attach(second, c);
        withoutFlag(second);
        assertThat(personalProposal(c).has("referencesOnRequest")).isFalse();
        long personal =
                queries.proposals(c, null, 100).stream()
                        .filter(p -> p.kind().equals("PERSONAL_INFO"))
                        .count();
        publishTemplate(second, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        assertThat(
                        queries.proposals(c, null, 100).stream()
                                .filter(p -> p.kind().equals("PERSONAL_INFO"))
                                .count())
                .isEqualTo(personal);
        assertThat(personalProposal(c).path("referencesOnRequest").asBoolean()).isTrue();
        var proposal =
                queries.proposals(c, null, 100).stream()
                        .filter(p -> p.kind().equals("PERSONAL_INFO"))
                        .findFirst()
                        .orElseThrow();
        var edited =
                new ObjectMapper()
                        .createObjectNode()
                        .put("objective", "Muc tieu sua")
                        .put("hometown", "Hà Nội")
                        .put("hometownProvince", "Forged")
                        .put("referencesOnRequest", false);
        decide(c, proposal.id(), "EDIT", edited);
        assertThat(flag(c)).isFalse();
        assertThat(queries.detail(c).basic().path("objective").asString())
                .isEqualTo("Muc tieu sua");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"BASIC\"::text FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                c))
                .doesNotContain("hometownProvince");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT \"HOMETOWN_PROVINCE\" FROM \"CANDIDATE\".\"PROFILES\" WHERE \"CANDIDATE_ID\"=?",
                                String.class,
                                c))
                .isEqualTo("Hà Nội");
    }

    private String flagOrigin(long c) {
        return queries.detail(c)
                .extensions()
                .path("personalInfo")
                .path("fields")
                .path("referencesOnRequest")
                .path("origin")
                .asString("");
    }

    private void hrFlag(long c, tools.jackson.databind.JsonNode value) {
        candidates.basic(
                c,
                queries.detail(c).version(),
                new ObjectMapper().createObjectNode().set("referencesOnRequest", value),
                false,
                "hr");
    }

    @Test
    void hrTurningTheFlagOffIsKeptByLaterPublications() throws Exception {
        var first = imported();
        publishTemplate(first, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        long c = profile(first).id();
        assertThat(flag(c)).isTrue();
        hrFlag(c, new ObjectMapper().getNodeFactory().booleanNode(false));
        assertThat(flag(c)).isFalse();
        assertThat(flagOrigin(c)).isEqualTo("USER");
        var second = imported();
        attach(second, c);
        publishTemplate(second, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        assertThat(flag(c)).isFalse();
        assertThat(flagOrigin(c)).isEqualTo("USER");
        assertThat(
                        queries.proposals(c, null, 100).stream()
                                .filter(p -> p.kind().equals("PERSONAL_INFO"))
                                .filter(p -> p.data().path("referencesOnRequest").asBoolean()))
                .isEmpty();
    }

    @Test
    void explicitHrChoiceNotToHaveTheFlagIsRememberedEvenWhenItWasAlreadyOff() throws Exception {
        var first = imported();
        withoutFlag(first);
        long c = profile(first).id();
        assertThat(flag(c)).isFalse();
        hrFlag(c, new ObjectMapper().getNodeFactory().booleanNode(false));
        assertThat(flagOrigin(c)).isEqualTo("USER");
        var second = imported();
        attach(second, c);
        publishTemplate(second, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        assertThat(flag(c)).isFalse();
    }

    @Test
    void hrTurningTheFlagOnIsKept() throws Exception {
        var first = imported();
        withoutFlag(first);
        long c = profile(first).id();
        hrFlag(c, new ObjectMapper().getNodeFactory().booleanNode(true));
        assertThat(flag(c)).isTrue();
        assertThat(flagOrigin(c)).isEqualTo("USER");
        var second = imported();
        attach(second, c);
        withoutFlag(second);
        assertThat(flag(c)).isTrue();
        assertThat(flagOrigin(c)).isEqualTo("USER");
    }

    @Test
    void flagOfWrongTypeIsRejectedInBasicEditAndInEditedProposal() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long c = profile(first).id();
        assertThatThrownBy(() -> hrFlag(c, new ObjectMapper().getNodeFactory().stringNode("yes")))
                .hasMessage("VALIDATION_ERROR");
        var second = document();
        attach(second, c);
        publishTemplate(second, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        var proposal =
                queries.proposals(c, null, 100).stream()
                        .filter(p -> p.kind().equals("PERSONAL_INFO"))
                        .findFirst()
                        .orElseThrow();
        var edited =
                new ObjectMapper()
                        .createObjectNode()
                        .put("objective", "Muc tieu sua")
                        .put("referencesOnRequest", "yes");
        assertThatThrownBy(() -> decide(c, proposal.id(), "EDIT", edited))
                .hasMessage("VALIDATION_ERROR");
        assertThat(flag(c)).isFalse();
    }

    private void hrDelete(long c, String section, String table) {
        long item =
                (Long)
                        rows(table, c).stream()
                                .filter(r -> !(Boolean) r.get("DELETED"))
                                .findFirst()
                                .orElseThrow()
                                .get("ID");
        hrEdits.edit(c, queries.detail(c).version(), section, item, null, "DELETE", "hr");
    }

    @Test
    void hrDeletedTemplateRowsAreNotResurrectedByRepublishOrAnotherDocument() throws Exception {
        var first = imported();
        publishTemplate(first, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        long c = profile(first).id();
        assertThat(rows("LINKS", c).getFirst()).containsEntry("SOURCE", "TEXT");
        hrDelete(c, "links", "LINKS");
        hrDelete(c, "salaries", "SALARIES");
        hrDelete(c, "references", "REFERENCES");
        hrDelete(c, "achievements", "ACHIEVEMENTS");
        assertThat(rows("LINKS", c).getFirst())
                .containsEntry("DELETED", true)
                .containsEntry("ORIGIN", "USER")
                .containsEntry("SOURCE", null);
        assertThat(
                        jdbc.queryForList(
                                "SELECT \"ACTION\" FROM \"CANDIDATE\".\"HISTORY\" WHERE \"CANDIDATE_ID\"=? AND \"ACTION\" LIKE 'DELETE_%'",
                                String.class, c))
                .containsExactlyInAnyOrder(
                        "DELETE_LINK", "DELETE_SALARY", "DELETE_REFERENCE", "DELETE_ACHIEVEMENT");
        publishTemplate(first, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        var second = imported();
        attach(second, c);
        publishTemplate(second, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        for (String table : List.of("REFERENCES", "ACHIEVEMENTS", "SALARIES", "LINKS"))
            assertThat(active(table, c)).as(table).isEmpty();
    }

    private void editUserOwnedFlagProposal(Boolean explicit) throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long c = profile(first).id();
        hrFlag(c, new ObjectMapper().getNodeFactory().booleanNode(false));
        var second = document();
        attach(second, c);
        publishTemplate(second, "github.com/abc", "15 triệu/tháng", "Nguyen Thu");
        var proposal =
                queries.proposals(c, null, 100).stream()
                        .filter(p -> p.kind().equals("PERSONAL_INFO"))
                        .findFirst()
                        .orElseThrow();
        var edit = new ObjectMapper().createObjectNode().put("objective", "Muc tieu sua");
        if (explicit != null) edit.put("referencesOnRequest", explicit);
        decide(c, proposal.id(), "EDIT", edit);
        assertThat(flag(c)).isEqualTo(explicit != null && explicit);
        assertThat(flagOrigin(c)).isEqualTo("USER");
    }

    @Test
    void editedProposalWithoutFlagKeyKeepsTheUserOwnedFlag() throws Exception {
        editUserOwnedFlagProposal(null);
    }

    @Test
    void explicitFlagInEditedProposalIsAUserDecisionEvenOverAUserOwnedFlag() throws Exception {
        editUserOwnedFlagProposal(true);
    }

    @Test
    void enabledFlagIsNotNewsForALaterPublication() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long c = profile(first).id();
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"PROFILES\" SET \"REFERENCES_ON_REQUEST\"=true WHERE \"CANDIDATE_ID\"=?",
                c);
        var second = imported();
        attach(second, c);
        templateFactory =
                (body, t) -> t.set("referencesOnRequest", evidence(body, "Co the cung cap"));
        publish(second, raw(), 5);
        assertThat(
                        queries.detail(c)
                                .extensions()
                                .path("personalInfo")
                                .path("fields")
                                .has("referencesOnRequest"))
                .isFalse();
        assertThat(
                        queries.proposals(c, null, 100).stream()
                                .filter(p -> p.kind().equals("PERSONAL_INFO")))
                .isEmpty();
    }

    private static List<Map<String, Object>> shape(List<Map<String, Object>> rows) {
        var keep =
                List.of(
                        "STATE",
                        "ORIGIN",
                        "NAME_FOLDED",
                        "SCHOOL_FOLDED",
                        "LANGUAGE_KEY",
                        "YEAR",
                        "DOMAIN_CODE");
        return rows.stream()
                .map(
                        r ->
                                r.entrySet().stream()
                                        .filter(e -> keep.contains(e.getKey()))
                                        .collect(
                                                java.util.stream.Collectors.toMap(
                                                        Map.Entry::getKey, Map.Entry::getValue)))
                .toList();
    }

    @Test
    void secondImportedDocumentInsertsWithoutProposalAndMergesOnRead() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long candidate = profile(first).id();
        var second = imported();
        attach(second, candidate);
        publishExtended(second, raw(), content("Kotlin", "Ví Mây"));
        assertThat(queries.proposals(candidate, null, 100)).isEmpty();
        assertThat(rows("SKILLS", candidate)).hasSize(2);
        var extended = profile(first).extended();
        assertThat(extended.skills())
                .singleElement()
                .satisfies(s -> assertThat(s.sources()).hasSize(2));
        assertThat(extended.languages()).hasSize(1);
    }

    @Test
    void uploadedSecondDocumentProposesOnceAndAcceptInsertsConfirmedRows() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long candidate = profile(first).id();
        var second = document();
        attach(second, candidate);
        String different = raw().replace("2018", "2019");
        publishExtended(second, different, content("Kotlin", "Ví Mây"));
        var open = queries.proposals(candidate, null, 100);
        // Kotlin/language/cert/education already exist (same keys) so only the experience is new.
        assertThat(open)
                .singleElement()
                .satisfies(p -> assertThat(p.kind()).isEqualTo("EXPERIENCE"));
        assertThat(open.getFirst().data().path("products")).hasSize(1);
        publishExtended(second, different, content("Kotlin", "Ví Mây"));
        assertThat(queries.proposals(candidate, null, 100)).isEqualTo(open);

        publishExtended(second, different, content("Rust", "Ví Mây"));
        var proposals = queries.proposals(candidate, null, 100);
        var skillProposal = proposals.stream().filter(p -> p.kind().equals("EXTENDED")).toList();
        assertThat(skillProposal).hasSize(1);
        assertThat(skillProposal.getFirst().data().path("section").asString()).isEqualTo("skills");
        publishExtended(second, different, content("Rust", "Ví Mây"));
        assertThat(queries.proposals(candidate, null, 100)).hasSameSizeAs(proposals);

        long version = profile(first).version();
        var proposal = skillProposal.getFirst();
        assertThatThrownBy(
                        () ->
                                reviews.decide(
                                        candidate,
                                        version,
                                        proposal.id(),
                                        "EDIT",
                                        null,
                                        null,
                                        "synthetic-reviewer"))
                .hasMessageContaining("VALIDATION_ERROR");
        var accepted =
                reviews.decide(
                        candidate,
                        version,
                        proposal.id(),
                        "ACCEPT",
                        null,
                        null,
                        "synthetic-reviewer");
        assertThat(rows("SKILLS", candidate))
                .anySatisfy(
                        row -> {
                            assertThat(row.get("NAME_FOLDED")).isEqualTo("rust");
                            assertThat(row.get("STATE")).isEqualTo("CONFIRMED");
                            assertThat(row.get("DOCUMENT_ID")).isEqualTo(second.getId());
                        });
        // Accepting the position proposal attaches its product to the new position only.
        var experience =
                proposals.stream()
                        .filter(p -> p.kind().equals("EXPERIENCE"))
                        .findFirst()
                        .orElseThrow();
        var decided =
                reviews.decide(
                        candidate,
                        accepted.version(),
                        experience.id(),
                        "ACCEPT",
                        null,
                        null,
                        "synthetic-reviewer");
        var stored =
                jdbc.queryForObject(
                        "SELECT \"DATA\"::text FROM \"CANDIDATE\".\"EXPERIENCES\" WHERE \"DOCUMENT_ID\"=?",
                        String.class,
                        second.getId());
        assertThat(stored).doesNotContain("\"products\"");
        assertThat(decided.extended().products())
                .singleElement()
                .satisfies(p -> assertThat(p.sources()).hasSize(2));
        assertThat(rows("EXPERIENCE_PRODUCTS", candidate))
                .anySatisfy(row -> assertThat(row.get("STATE")).isEqualTo("UNVERIFIED"));
    }

    @Test
    void hrRowsAreNotOverwrittenAndTombstonesAreNotRevived() throws Exception {
        var doc = imported();
        publishExtended(doc, raw(), content("Kotlin", "Ví Mây"));
        long candidate = profile(doc).id();
        publishExtended(
                doc,
                raw(),
                (body, extended) -> {
                    content("Kotlin", "Ví Mây").fill(body, extended);
                    named(body, extended.withArray("skills"), "name", "Swift");
                    named(body, extended.withArray("skills"), "name", "Gone Tool");
                });
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"SKILLS\" SET \"STATE\"='CONFIRMED' WHERE \"NAME_FOLDED\"='kotlin' AND NOT \"DELETED\" AND \"CANDIDATE_ID\"=?",
                candidate);
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"SKILLS\" SET \"DELETED\"=true,\"STATE\"='EDITED',\"ORIGIN\"='USER' WHERE \"NAME_FOLDED\"='gone tool' AND NOT \"DELETED\" AND \"CANDIDATE_ID\"=?",
                candidate);
        long version = profile(doc).version();
        publishExtended(
                doc,
                raw(),
                (body, extended) -> {
                    content("Kotlin", "Ví Mây").fill(body, extended);
                    named(body, extended.withArray("skills"), "name", "Swift");
                    named(body, extended.withArray("skills"), "name", "GONE  tool");
                    named(body, extended.withArray("skills"), "name", "Zig");
                });
        var active =
                rows("SKILLS", candidate).stream()
                        .filter(r -> !(Boolean) r.get("DELETED"))
                        .toList();
        assertThat(active)
                .extracting(r -> r.get("NAME_FOLDED") + ":" + r.get("STATE"))
                .containsExactlyInAnyOrder(
                        "kotlin:CONFIRMED", "swift:UNVERIFIED", "zig:UNVERIFIED");
        assertThat(profile(doc).version()).isGreaterThan(version);
        assertThat(queries.proposals(candidate, null, 100)).isEmpty();
    }

    private Extended withSkills(Extended base, String... names) {
        return (body, extended) -> {
            base.fill(body, extended);
            for (var name : names) named(body, extended.withArray("skills"), "name", name);
        };
    }

    private Profile decide(
            long candidate,
            UUID proposal,
            String decision,
            tools.jackson.databind.JsonNode edited) {
        return reviews.decide(
                candidate,
                queries.detail(candidate).version(),
                proposal,
                decision,
                null,
                edited,
                "synthetic-reviewer");
    }

    private List<Map<String, Object>> active(String table, long candidate) {
        return rows(table, candidate).stream().filter(r -> !(Boolean) r.get("DELETED")).toList();
    }

    @Test
    void republishWithChangedDetailsSupersedesAndInsertsNewRowsWithNewResult() throws Exception {
        var doc = imported();
        publishExtended(doc, raw(), content("Kotlin", "Ví Mây"));
        long candidate = profile(doc).id();
        long result =
                publishExtended(
                        doc,
                        raw(),
                        (body, extended) -> {
                            content("Kotlin", "Ví Mây").fill(body, extended);
                            ((ObjectNode) extended.withArray("languages").get(0))
                                    .put("level", "C1");
                            ((ObjectNode) extended.withArray("certificates").get(0))
                                    .put("issuer", "Viện Mẫu")
                                    .put("year", 2021);
                        });
        assertThat(active("LANGUAGES", candidate))
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.get("LEVEL_RAW")).isEqualTo("C1");
                            assertThat(r.get("RESULT_ID")).isEqualTo(result);
                        });
        assertThat(rows("LANGUAGES", candidate)).hasSize(2);
        assertThat(active("CERTIFICATES", candidate))
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.get("ISSUER_RAW")).isEqualTo("Viện Mẫu");
                            assertThat(r.get("YEAR")).isEqualTo(2021);
                            assertThat(r.get("RESULT_ID")).isEqualTo(result);
                        });
    }

    @Test
    void reviewRepublishWithProtectedRowProposesAndKeepsProtectedRow() throws Exception {
        var doc = document();
        publishExtended(doc, raw(), content("Kotlin", "Ví Mây"));
        long candidate = profile(doc).id();
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"SKILLS\" SET \"STATE\"='CONFIRMED' WHERE \"CANDIDATE_ID\"=?",
                candidate);
        publishExtended(doc, raw(), withSkills(content("Kotlin", "Ví Mây"), "Rust"));
        var proposals = queries.proposals(candidate, null, 100);
        assertThat(proposals)
                .singleElement()
                .satisfies(
                        p -> {
                            assertThat(p.kind()).isEqualTo("EXTENDED");
                            assertThat(p.data().path("section").asString()).isEqualTo("skills");
                            assertThat(p.data().path("items")).hasSize(1);
                        });
        assertThat(rows("SKILLS", candidate))
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.get("STATE")).isEqualTo("CONFIRMED");
                            assertThat(r.get("DELETED")).isEqualTo(false);
                        });
        publishExtended(doc, raw(), withSkills(content("Kotlin", "Ví Mây"), "Rust"));
        assertThat(queries.proposals(candidate, null, 100)).hasSize(1);
        decide(candidate, proposals.getFirst().id(), "REJECT", null);
        assertThat(queries.proposals(candidate, null, 100)).isEmpty();
        assertThat(rows("SKILLS", candidate)).hasSize(1);
    }

    @Test
    void reviewTombstoneIsNeitherRevivedNorProposed() throws Exception {
        var doc = document();
        publishExtended(doc, raw(), content("Kotlin", "Ví Mây"));
        long candidate = profile(doc).id();
        jdbc.update(
                "UPDATE \"CANDIDATE\".\"SKILLS\" SET \"DELETED\"=true,\"STATE\"='EDITED',\"ORIGIN\"='USER' WHERE \"CANDIDATE_ID\"=?",
                candidate);
        publishExtended(doc, raw(), content("Kotlin", "Ví Mây"));
        assertThat(queries.proposals(candidate, null, 100)).isEmpty();
        assertThat(active("SKILLS", candidate)).isEmpty();
        assertThat(rows("SKILLS", candidate)).hasSize(1);
    }

    @Test
    void productsWithoutAnInsertedPositionAreDropped() throws Exception {
        var doc = imported();
        publishExtended(doc, raw(), content("Kotlin", "Ví Mây"));
        var before = profile(doc);
        long candidate = before.id();
        candidates.editExperience(
                candidate,
                before.version(),
                before.experiences().getFirst().id(),
                null,
                "CONFIRM",
                "synthetic-reviewer");
        publishExtended(
                doc,
                raw(),
                (body, extended) -> {
                    content("Other", "Sản Phẩm Khác").fill(body, extended);
                    var orphan = extended.withArray("products").addObject();
                    orphan.put("experienceLocalId", "llm-999").put("name", "Orphan");
                    orphan.putObject("evidence").set("name", evidence(body, "Orphan"));
                });
        // The only position is HR-confirmed (protected), so no new product is attached anywhere.
        assertThat(rows("EXPERIENCE_PRODUCTS", candidate))
                .singleElement()
                .satisfies(r -> assertThat(r.get("NAME_RAW")).isEqualTo("Ví Mây"));
    }

    @Test
    void editingAPositionProposalReusesOriginalProductsOnlyWhenKept() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long candidate = profile(first).id();
        var second = document();
        attach(second, candidate);
        publishExtended(second, raw().replace("2018", "2019"), content("Kotlin", "Ví Mây"));
        var proposal = positionProposal(candidate);
        var edited = proposal.data().deepCopy();
        ((ObjectNode) edited.path("products").get(0)).put("name", "HR typed value");
        decide(candidate, proposal.id(), "EDIT", edited);
        assertThat(
                        rows("EXPERIENCE_PRODUCTS", candidate).stream()
                                .filter(r -> second.getId().equals(r.get("DOCUMENT_ID")))
                                .toList())
                .singleElement()
                .satisfies(
                        r -> {
                            assertThat(r.get("NAME_RAW")).isEqualTo("Ví Mây");
                            assertThat(r.get("ORIGIN")).isEqualTo("MAPPING");
                            assertThat(r.get("STATE")).isEqualTo("UNVERIFIED");
                        });
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM \"CANDIDATE\".\"EXPERIENCES\" WHERE \"DATA\"::text LIKE '%\"products\"%'",
                                Integer.class))
                .isZero();
    }

    @Test
    void editingAPositionProposalWithoutProductsDropsThem() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long candidate = profile(first).id();
        var second = document();
        attach(second, candidate);
        publishExtended(second, raw().replace("2018", "2019"), content("Kotlin", "Ví Mây"));
        var proposal = positionProposal(candidate);
        var edited = (ObjectNode) proposal.data().deepCopy();
        edited.remove("products");
        decide(candidate, proposal.id(), "EDIT", edited);
        assertThat(rows("EXPERIENCE_PRODUCTS", candidate)).hasSize(1);
    }

    @Test
    void editingAPositionProposalWithEmptyProductsDropsThem() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long candidate = profile(first).id();
        var second = document();
        attach(second, candidate);
        publishExtended(second, raw().replace("2018", "2019"), content("Kotlin", "Ví Mây"));
        var proposal = positionProposal(candidate);
        var edited = (ObjectNode) proposal.data().deepCopy();
        edited.putArray("products");
        decide(candidate, proposal.id(), "EDIT", edited);
        assertThat(rows("EXPERIENCE_PRODUCTS", candidate)).hasSize(1);
    }

    @Test
    void editingAPositionProposalWithNullProductsDropsThem() throws Exception {
        var first = imported();
        publishExtended(first, raw(), content("Kotlin", "Ví Mây"));
        long candidate = profile(first).id();
        var second = document();
        attach(second, candidate);
        publishExtended(second, raw().replace("2018", "2019"), content("Kotlin", "Ví Mây"));
        var proposal = positionProposal(candidate);
        var edited = (ObjectNode) proposal.data().deepCopy();
        edited.putNull("products");
        decide(candidate, proposal.id(), "EDIT", edited);
        assertThat(rows("EXPERIENCE_PRODUCTS", candidate)).hasSize(1);
    }

    private com.cvcompass.backend.candidate.dto.Proposal positionProposal(long candidate) {
        return queries.proposals(candidate, null, 100).stream()
                .filter(p -> p.kind().equals("EXPERIENCE"))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void extendedOnlyEnvelopeIsUsable() throws Exception {
        var doc = imported();
        long result =
                publishExtended(
                        doc,
                        raw(),
                        (body, extended) -> {
                            body.putArray("experiences");
                            named(body, extended.withArray("skills"), "name", "Kotlin");
                        });
        assertThat(ledger(result)).isEqualTo("PUBLISHED");
        assertThat(rows("SKILLS", profile(doc).id())).hasSize(1);
    }

    @Test
    void acceptRejectsUnknownSectionAndSkipsKeysActiveInTheDocument() throws Exception {
        var doc = imported();
        long result = publishExtended(doc, raw(), content("Kotlin", "Ví Mây"));
        long candidate = profile(doc).id();
        var bogus = UUID.randomUUID();
        var valid = UUID.randomUUID();
        var insert =
                "INSERT INTO \"CANDIDATE\".\"PROPOSALS\" (\"ID\",\"CANDIDATE_ID\",\"RESULT_ID\",\"DOCUMENT_ID\",\"DATA\",\"KIND\") VALUES (?,?,?,?,?::jsonb,'EXTENDED')";
        jdbc.update(
                insert,
                bogus,
                candidate,
                result,
                doc.getId(),
                "{\"section\":\"bogus\",\"items\":[]}");
        jdbc.update(
                insert,
                valid,
                candidate,
                result,
                doc.getId(),
                "{\"section\":\"skills\",\"items\":[{\"name\":\"kotlin\"},{\"name\":\"Rust\"}]}");
        assertThatThrownBy(() -> decide(candidate, bogus, "ACCEPT", null))
                .hasMessageContaining("VALIDATION_ERROR");
        decide(candidate, valid, "ACCEPT", null);
        assertThat(
                        rows("SKILLS", candidate).stream()
                                .map(r -> r.get("NAME_FOLDED") + ":" + r.get("STATE"))
                                .toList())
                .containsExactlyInAnyOrder("kotlin:UNVERIFIED", "rust:CONFIRMED");
    }

    private CvDocument imported() {
        var doc = document();
        long batch =
                jdbc.queryForObject(
                        "INSERT INTO \"INGESTION\".\"IMPORT_BATCHES\" (\"TOTAL_FILES\",\"STATUS\") VALUES (1,'PENDING') RETURNING \"ID\"",
                        Long.class);
        jdbc.update(
                "UPDATE \"INGESTION\".\"DOCUMENTS\" SET \"BATCH_ID\"=? WHERE \"ID\"=?",
                batch,
                doc.getId());
        return doc;
    }

    private void attach(CvDocument doc, long candidate) {
        new TransactionTemplate(transactions)
                .executeWithoutResult(
                        status -> assertThat(sources.attach(doc.getId(), candidate)).isTrue());
    }

    private Profile profile(CvDocument doc) {
        return queries.detail(
                jdbc.queryForObject(
                        "SELECT \"CANDIDATE_ID\" FROM \"INGESTION\".\"DOCUMENTS\" WHERE \"ID\"=?",
                        Long.class,
                        doc.getId()));
    }

    private String ledger(long result) {
        return jdbc.queryForObject(
                "SELECT \"STATUS\" FROM \"CANDIDATE\".\"PUBLICATIONS\" WHERE \"RESULT_ID\"=?",
                String.class,
                result);
    }

    private long publish(CvDocument doc, String raw, int schema) throws Exception {
        long result = result(doc, raw, schema);
        var completed = new CompletedMappings(new CompletedMappingRepository(jdbc), json);
        var stored = completed.read(result).orElseThrow();
        assertThat(stored.schemaVersion()).isEqualTo(schema);
        assertThat(json.readTree(stored.body()).path("schemaVersion").asInt()).isEqualTo(schema);
        assertThat(completed.publishable(stored)).isPresent();
        assertThat(publication.publish(result)).isTrue();
        return result;
    }

    private ObjectNode publicationBody(ObjectNode body, int schema) {
        if (schema != 2) {
            body.put("schemaVersion", schema)
                    .put(
                            "engineVersion",
                            schema == 3
                                    ? "llm-extraction/1.0"
                                    : schema == 4 ? "llm-extraction/2.0" : "llm-extraction/3.0");
            var personal = body.putObject("personalInfo");
            for (String field :
                    com.cvcompass.backend.mapping.dto.MappingVersions.personalResultFields(
                            "llm-extraction/1.0")) {
                var value =
                        personal.putObject(field).put("enabled", true).put("state", "NOT_FOUND");
                value.putNull("raw");
                value.putNull("normalized");
                value.putArray("evidence");
                value.putArray("issues");
                value.putArray("alternatives");
            }
            if (schema >= 4) {
                var extended = body.putObject("extended");
                for (String section :
                        List.of("products", "skills", "education", "languages", "certificates"))
                    extended.putArray(section);
                if (extendedFactory != null) extendedFactory.accept(body, extended);
                if (schema == 5) {
                    var template = body.putObject("template");
                    template.putNull("objective").putNull("hometown").putNull("salary");
                    template.putNull("referencesOnRequest");
                    template.putArray("references");
                    template.putArray("achievements");
                    template.putArray("links");
                    if (templateFactory != null) templateFactory.accept(body, template);
                }
            }
        }
        return body;
    }

    private static final IsolatedPostgresSchema DATABASE = new IsolatedPostgresSchema();
    static final List<StorageKey> KEYS = new ArrayList<>();
    private static final byte[] PDF = M11SyntheticPdf.create();
    private static final String HASH = "a".repeat(64);
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired PublicationService publication;
    @Autowired CandidateService candidates;
    @Autowired com.cvcompass.backend.candidate.service.ExtendedEditService hrEdits;
    @Autowired com.cvcompass.backend.candidate.service.CandidateReviewService reviews;
    @Autowired CandidateQueryService queries;
    @Autowired CandidateRevisionService revisions;
    @Autowired MappingService mapping;
    @Autowired MappingRepository mappingResults;
    @Autowired OcrJobService ocr;
    @Autowired CvDocumentRepository documents;
    @Autowired CvProcessingJobRepository jobs;
    @Autowired FileStorageService storage;
    @Autowired PlatformTransactionManager transactions;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        DATABASE.configure(registry);
    }

    @AfterAll
    static void cleanup() throws Exception {
        var context =
                new TestContextManager(ExperiencePublicationIntegrationTests.class)
                        .getTestContext();
        var storage = context.getApplicationContext().getBean(FileStorageService.class);
        for (var key : KEYS) storage.delete(key);
        context.markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
        DATABASE.close();
    }

    CvDocument document() {
        var file = storage.store(new ByteArrayInputStream(PDF));
        KEYS.add(file.key());
        var d = new CvDocument();
        d.setOriginalFilename("synthetic M11\r\nname.pdf");
        d.setStoragePath(file.key().value());
        d.setFileSize(file.sizeBytes());
        d.setMimeType("application/pdf");
        d.setSha256(file.sha256());
        d.setStatus(DocumentStatus.PENDING);
        return documents.saveAndFlush(d);
    }

    long result(CvDocument doc, String raw, int schema) throws Exception {
        var job = new CvProcessingJob();
        job.setDocument(doc);
        job.setStatus(JobStatus.PENDING);
        job.setProfileRevision("synthetic-" + UUID.randomUUID());
        job.setGeneration(1);
        job.setMaxAttempts(3);
        job.setAttemptsStarted(0);
        job.setNextAttemptAt(Instant.parse("2026-01-01T00:00:00Z"));
        job.setAdmissionSnapshot(Map.of("synthetic_only", true));
        jobs.saveAndFlush(job);
        var request =
                new OcrClaimRequest(
                        "synthetic_worker", UUID.randomUUID(), HASH, job.getProfileRevision());
        var claim = ocr.claim(request).orElseThrow();
        var envelope = (ObjectNode) json.readTree(OcrFixtures.success(claim));
        var data = (ObjectNode) envelope.path("ocr_result");
        data.put("schema_version", "cv-compass.ocr/2.0");
        var page = (ObjectNode) data.path("pages").get(0);
        page.remove("text");
        page.put("raw_text", raw);
        if (raw == null) {
            page.put("status", "failed").put("method", "none").put("raw_text", "");
            page.putObject("error").put("code", "OCR_FAILED").put("stage", "ocr");
            data.put("status", "failed");
            envelope.put("exit_code", 2);
        }
        long extraction =
                ocr.complete(
                                new OcrAttemptKey(claim.attemptId(), request.workerId(), HASH),
                                envelope.toString())
                        .extractionId();
        long config;
        try (var stream = getClass().getResourceAsStream("/mapping/experience-config-v2.json")) {
            config =
                    mapping.register(
                            "experience-" + UUID.randomUUID(),
                            json.readValue(stream, ExperienceDefinition.class));
        }
        jdbc.update(
                "INSERT INTO \"MAPPING\".\"JOBS\" (\"EXTRACTION_ID\",\"CONFIG_ID\",\"ENGINE_VERSION\") VALUES (?,?,?)",
                extraction,
                config,
                "experience-mapping/2.0");
        var mappingClaim = mapping.claim().orElseThrow();
        var mapped = mapping.process(mappingClaim);
        if (schema == 2) mapping.complete(mappingClaim, mapped);
        else {
            // Publication fixtures must have their final envelope before the immutable insert.
            var body = publicationBody((ObjectNode) json.valueToTree(mapped), schema);
            String encoded = MappingDigests.canonical(body);
            new TransactionTemplate(transactions)
                    .executeWithoutResult(
                            status ->
                                    mappingResults.finish(
                                            mappingClaim.jobId(),
                                            schema,
                                            MappingDigests.sha256(encoded),
                                            mapped.quality(),
                                            encoded));
        }
        return jdbc.queryForObject(
                "SELECT \"ID\" FROM \"MAPPING\".\"RESULTS\" WHERE \"JOB_ID\"=?",
                Long.class,
                mappingClaim.jobId());
    }

    String raw() {
        return "WORK EXPERIENCE\nEmployer: Northstar Devices\nTitle: Engineering Manager\nDates: 2018 - 2021\nPartner: Synthetic Client";
    }
}
