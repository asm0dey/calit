package site.asm0dey.calit.web;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.Test;
import site.asm0dey.calit.domain.AvailabilityRule;
import site.asm0dey.calit.domain.BookingField;
import site.asm0dey.calit.domain.DateOverride;
import site.asm0dey.calit.domain.MeetingType;

@QuarkusTest
class AdminMeetingTypeDetailTest {
    @Inject
    EntityManager em;

    /**
     * Looks up a BookingField straight from the DB, bypassing the test thread's first-level
     * cache. The delete POST commits in its own request transaction; a plain findById here
     * would return the stale entity cached by the earlier {@code find(...)} read in the same
     * non-transactional test method, so we clear the context and re-query.
     */
    @Transactional
    BookingField reloadField(Long id) {
        em.clear();
        return BookingField.findById(id);
    }

    @Transactional
    Long seedType(String slug) {
        MeetingType t = new MeetingType();
        t.ownerId = 1L;
        t.name = "Detail Seed";
        t.slug = slug;
        t.durationMinutes = 30;
        t.persist();
        return t.id;
    }

    @Test
    void detailPageRendersSectionsAndEditForm() {
        var id = seedType("detail-render-" + System.nanoTime());
        given()
            .cookie("quarkus-credential", FormAuth.login())
            .when()
            .get("/me/meeting-types/" + id)
            .then()
            .statusCode(200)
            .body(containsString("Detail Seed"))
            .body(containsString("Booking fields"))
            .body(containsString("Working hours"))
            .body(containsString("Date overrides"))
            .body(containsString("name=\"name\""))
            .body(containsString("name=\"bufferBeforeMinutes\""));
    }

    @Test
    void detailPageRequiresAuth() {
        var id = seedType("detail-auth-" + System.nanoTime());
        given().redirects().follow(false).when().get("/me/meeting-types/" + id).then().statusCode(302);
    }

    @Test
    void editPersistsBasicsAndBuffers() {
        var id = seedType("detail-edit-" + System.nanoTime());
        given()
            .cookie("quarkus-credential", FormAuth.login())
            .contentType("application/x-www-form-urlencoded")
            .formParam("name", "Renamed Type")
            // blank -> regenerate from name
            .formParam(
                    // blank -> regenerate from name
                    "slug",
                    "")
            .formParam("durationMinutes", "45")
            .formParam("bufferBeforeMinutes", "5")
            .formParam("bufferAfterMinutes", "20")
            .formParam("minNoticeMinutes", "0")
            .formParam("horizonDays", "60")
            .formParam("locationType", "PHONE")
            .formParam("locationDetail", "+1-555-0123")
            .formParam("slotIntervalMinutes", "")
            .when()
            .post("/me/meeting-types/" + id + "/edit")
            .then()
            .statusCode(200);

        MeetingType t = MeetingType.findById(id);
        assertThat(t.name).isEqualTo("Renamed Type");
        assertThat(t.slug).isEqualTo("renamed-type");
        assertThat(t.durationMinutes).isEqualTo(45);
        assertThat(t.bufferBeforeMinutes).isEqualTo(5);
        assertThat(t.bufferAfterMinutes).isEqualTo(20);
        assertThat(t.locationType).isEqualTo(MeetingType.LocationType.PHONE);
    }

    @Test
    void addsBookingFieldScopedToThisType() {
        var id = seedType("detail-fields-" + System.nanoTime());
        var key = "linkedin-" + System.nanoTime();
        given()
            .cookie("quarkus-credential", FormAuth.login())
            .contentType("application/x-www-form-urlencoded")
            .formParam("label", "LinkedIn")
            .formParam("fieldKey", key)
            .formParam("type", "SHORT_TEXT")
            .formParam("required", "on")
            .formParam("position", "1")
            .when()
            .post("/me/meeting-types/" + id + "/booking-fields")
            .then()
            .statusCode(200)
            .body(containsString("LinkedIn"));

        BookingField f = BookingField.find("fieldKey", key).firstResult();
        assertThat(f).isNotNull();
        // scoped to THIS type, not global
        assertThat(f.meetingTypeId).isEqualTo(id);
    }

    @Test
    void deletesBookingFieldFromThisType() {
        var id = seedType("detail-fielddel-" + System.nanoTime());
        var key = "todelete-" + System.nanoTime();
        given()
            .cookie("quarkus-credential", FormAuth.login())
            .contentType("application/x-www-form-urlencoded")
            .formParam("label", "Temp")
            .formParam("fieldKey", key)
            .formParam("type", "SHORT_TEXT")
            .formParam("position", "1")
            .when()
            .post("/me/meeting-types/" + id + "/booking-fields")
            .then()
            .statusCode(200);

        BookingField f = BookingField.find("fieldKey", key).firstResult();
        given()
            .cookie("quarkus-credential", FormAuth.login())
            .contentType("application/x-www-form-urlencoded")
            .when()
            .post("/me/meeting-types/" + id + "/booking-fields/" + f.id + "/delete")
            .then()
            .statusCode(200);

        assertThat(reloadField(f.id)).isNull();
    }

    @Test
    void addsWorkingHourRuleScopedToThisType() {
        var id = seedType("detail-hours-" + System.nanoTime());
        given()
            .cookie("quarkus-credential", FormAuth.login())
            .contentType("application/x-www-form-urlencoded")
            .formParam("dayOfWeek", "WEDNESDAY")
            .formParam("startTime", "09:00")
            .formParam("endTime", "12:00")
            .when()
            .post("/me/meeting-types/" + id + "/availability")
            .then()
            .statusCode(200)
            // humanized label
            .body(containsString("Wednesday"));

        long count = AvailabilityRule.count("meetingTypeId = ?1", id);
        assertThat(count).isOne();
    }

    @Test
    void addsDateOverrideScopedToThisType() {
        var id = seedType("detail-override-" + System.nanoTime());
        given()
            .cookie("quarkus-credential", FormAuth.login())
            .contentType("application/x-www-form-urlencoded")
            .formParam("date", "2026-12-24")
            .formParam("windowStart", "09:00")
            .formParam("windowEnd", "11:00")
            .when()
            .post("/me/meeting-types/" + id + "/date-overrides")
            .then()
            .statusCode(200)
            .body(containsString("2026-12-24"));

        long count = DateOverride.count("meetingTypeId = ?1", id);
        assertThat(count).isOne();
    }

    @Test
    void editingUnknownTypeReturns404() {
        given()
            .cookie("quarkus-credential", FormAuth.login())
            .contentType("application/x-www-form-urlencoded")
            .formParam("name", "Nope")
            .formParam("slug", "")
            .formParam("durationMinutes", "30")
            .formParam("minNoticeMinutes", "0")
            .formParam("horizonDays", "60")
            .formParam("locationType", "GOOGLE_MEET")
            .formParam("locationDetail", "")
            .formParam("slotIntervalMinutes", "")
            .when()
            .post("/me/meeting-types/99999999/edit")
            .then()
            .statusCode(404);
    }

    @Test
    void addingOverrideWithGarbageDateReturns400AndPersistsNothing() {
        // The global MalformedDateTimeMapper (registered for DateTimeParseException) already turns
        // an unguarded LocalDate.parse(date) into a clean 400 here — verified empirically, not
        // assumed. This test pins that behaviour.
        var id = seedType("detail-override-garbage-" + System.nanoTime());
        given()
            .cookie("quarkus-credential", FormAuth.login())
            .contentType("application/x-www-form-urlencoded")
            .formParam("date", "not-a-date")
            .when()
            .post("/me/meeting-types/" + id + "/date-overrides")
            .then()
            .statusCode(400);

        assertThat(DateOverride.count("meetingTypeId = ?1", id)).isZero();
    }

    @Test
    void addingFieldToUnknownTypeReturns404() {
        given()
            .cookie("quarkus-credential", FormAuth.login())
            .contentType("application/x-www-form-urlencoded")
            .formParam("label", "X")
            .formParam("fieldKey", "x")
            .formParam("type", "SHORT_TEXT")
            .formParam("position", "0")
            .when()
            .post("/me/meeting-types/99999999/booking-fields")
            .then()
            .statusCode(404);
    }
}
