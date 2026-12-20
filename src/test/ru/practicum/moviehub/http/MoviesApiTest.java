package ru.practicum.moviehub.http;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.practicum.moviehub.api.ErrorResponse;
import ru.practicum.moviehub.model.Movie;
import ru.practicum.moviehub.store.MoviesStore;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Year;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class MoviesApiTest {
    private static final String BASE = "http://localhost:8080";
    private static final String CT_JSON = "application/json; charset=UTF-8";
    private static MoviesServer server;
    private static HttpClient client;
    private static MoviesStore store;
    private final Gson gson = new Gson();

    @BeforeAll
    static void beforeAll() {
        store = new MoviesStore();
        server = new MoviesServer(store, 8080);
        server.start();
        client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    @BeforeEach
    void beforeEach() {
        store.clear();
    }

    @AfterAll
    static void afterAll() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void getMovies_whenEmpty_returnsEmptyArray() throws Exception {
        HttpResponse<String> response = get("/movies");
        assertJsonStatus(response, 200);
        assertEquals(List.of(), movies(response));
    }

    @Test
    void getMovies_whenNotEmpty_returnsAddedMovies() throws Exception {
        Movie first = add("Первый фильм", 2000);
        Movie second = add("Второй фильм", 2001);

        HttpResponse<String> response = get("/movies");
        assertJsonStatus(response, 200);
        List<Movie> items = movies(response);
        assertEquals(2, items.size());
        assertEquals(first.getId(), items.get(0).getId());
        assertEquals(second.getId(), items.get(1).getId());
        assertEquals("Первый фильм", items.get(0).getTitle());
        assertEquals(2001, items.get(1).getYear());
    }

    @Test
    void postMovie_whenValid_createsMovieWithId() throws Exception {
        HttpResponse<String> response = post(movieJson("Интерстеллар", 2014), CT_JSON);
        assertJsonStatus(response, 201);
        Movie movie = gson.fromJson(response.body(), Movie.class);
        assertTrue(movie.getId() > 0);
        assertEquals("Интерстеллар", movie.getTitle());
        assertEquals(2014, movie.getYear());
        assertJsonStatus(get("/movies/" + movie.getId()), 200);
    }

    @Test
    void postMovie_assignsDifferentIds() throws Exception {
        Movie first = add("Один", 2000);
        Movie second = add("Два", 2000);
        assertNotEquals(first.getId(), second.getId());
    }

    @Test
    void postMovie_whenTitleEmpty_returns422() throws Exception {
        assertValidationError(post(movieJson("", 2000), CT_JSON), "название");
    }

    @Test
    void postMovie_whenTitleBlank_returns422() throws Exception {
        assertValidationError(post(movieJson("   ", 2000), CT_JSON), "название");
    }

    @Test
    void postMovie_whenTitleTooLong_returns422() throws Exception {
        assertValidationError(post(movieJson("a".repeat(101), 2000), CT_JSON), "название");
    }

    @Test
    void postMovie_whenTitleExactly100Characters_createsMovie() throws Exception {
        assertJsonStatus(post(movieJson("a".repeat(100), 2000), CT_JSON), 201);
    }

    @Test
    void postMovie_whenYearTooEarly_returns422() throws Exception {
        assertValidationError(post(movieJson("Фильм", 1887), CT_JSON), "год");
    }

    @Test
    void postMovie_whenYearTooLate_returns422() throws Exception {
        assertValidationError(post(movieJson("Фильм", Year.now().getValue() + 2), CT_JSON), "год");
    }

    @Test
    void postMovie_whenYearAtBoundaries_createsMovie() throws Exception {
        assertJsonStatus(post(movieJson("Старый", 1888), CT_JSON), 201);
        assertJsonStatus(post(movieJson("Новый", Year.now().getValue() + 1), CT_JSON), 201);
    }

    @Test
    void postMovie_whenBothFieldsInvalid_returnsBothDetails() throws Exception {
        ErrorResponse error = assertError(post(movieJson("", 1887), CT_JSON), 422);
        assertEquals(2, error.getDetails().size());
        assertEquals(0, movies(get("/movies")).size());
    }

    @Test
    void postMovie_whenContentTypeWrong_returns415() throws Exception {
        assertError(post(movieJson("Фильм", 2000), "text/plain"), 415);
    }

    @Test
    void postMovie_whenContentTypeMissing_returns415() throws Exception {
        assertError(post(movieJson("Фильм", 2000), null), 415);
    }

    @Test
    void postMovie_whenContentTypeJsonWithoutCharset_createsMovie() throws Exception {
        assertJsonStatus(post(movieJson("Фильм", 2000), "application/json"), 201);
    }

    @Test
    void postMovie_whenMalformedJson_returns400() throws Exception {
        assertError(post("{\"title\":", CT_JSON), 400);
    }

    @Test
    void postMovie_whenUnquotedJsonKey_returns400() throws Exception {
        assertError(post("{title:\"Фильм\",\"year\":2000}", CT_JSON), 400);
    }

    @Test
    void postMovie_whenMissingFields_returns422() throws Exception {
        ErrorResponse error = assertError(post("{}", CT_JSON), 422);
        assertEquals(2, error.getDetails().size());
    }

    @Test
    void postMovie_whenYearIsString_returns422() throws Exception {
        assertValidationError(post("{\"title\":\"Фильм\",\"year\":\"2000\"}", CT_JSON), "год");
    }

    @Test
    void postMovie_whenYearFractional_returns422() throws Exception {
        assertValidationError(post("{\"title\":\"Фильм\",\"year\":2000.5}", CT_JSON), "год");
    }

    @Test
    void getMovie_whenFound_returnsMovie() throws Exception {
        Movie expected = add("Кино", 2020);
        HttpResponse<String> response = get("/movies/" + expected.getId());
        assertJsonStatus(response, 200);
        Movie actual = gson.fromJson(response.body(), Movie.class);
        assertEquals(expected.getId(), actual.getId());
        assertEquals(expected.getTitle(), actual.getTitle());
        assertEquals(expected.getYear(), actual.getYear());
    }

    @Test
    void getMovie_whenNotFound_returns404() throws Exception {
        assertError(get("/movies/999"), 404);
    }

    @Test
    void getMovie_whenIdNotNumber_returns400() throws Exception {
        assertError(get("/movies/abc"), 400);
    }

    @Test
    void deleteMovie_whenFound_returns204AndRemovesMovie() throws Exception {
        Movie movie = add("Удаляемый", 2000);
        HttpResponse<String> response = request("DELETE", "/movies/" + movie.getId(), null, null);
        assertJsonStatus(response, 204);
        assertTrue(response.body().isEmpty());
        assertError(get("/movies/" + movie.getId()), 404);
        assertEquals(0, movies(get("/movies")).size());
    }

    @Test
    void deleteMovie_whenNotFound_returns404() throws Exception {
        assertError(request("DELETE", "/movies/999", null, null), 404);
    }

    @Test
    void deleteMovie_whenIdNotNumber_returns400() throws Exception {
        assertError(request("DELETE", "/movies/abc", null, null), 400);
    }

    @Test
    void filterMovies_whenYearMatches_returnsMatchingMovies() throws Exception {
        Movie first = add("Один", 2000);
        add("Другой год", 2001);
        Movie second = add("Два", 2000);
        HttpResponse<String> response = get("/movies?year=2000");
        assertJsonStatus(response, 200);
        List<Movie> result = movies(response);
        assertEquals(2, result.size());
        assertEquals(first.getId(), result.get(0).getId());
        assertEquals(second.getId(), result.get(1).getId());
    }

    @Test
    void filterMovies_whenNoMatch_returnsEmptyArray() throws Exception {
        add("Фильм", 2000);
        HttpResponse<String> response = get("/movies?year=2001");
        assertJsonStatus(response, 200);
        assertTrue(movies(response).isEmpty());
    }

    @Test
    void filterMovies_whenYearNotNumber_returns400() throws Exception {
        assertError(get("/movies?year=abc"), 400);
    }

    @Test
    void filterMovies_whenYearEmpty_returns400() throws Exception {
        assertError(get("/movies?year="), 400);
    }

    @Test
    void filterMovies_whenUnknownParameter_returns400() throws Exception {
        assertError(get("/movies?foo=2000"), 400);
    }

    @Test
    void filterMovies_whenYearOutOfRange_returns400() throws Exception {
        assertError(get("/movies?year=1887"), 400);
    }

    @Test
    void unsupportedMethodOnMovies_returns405() throws Exception {
        HttpResponse<String> response = request("PUT", "/movies", null, null);
        assertError(response, 405);
        assertEquals("GET, POST", response.headers().firstValue("Allow").orElse(""));
    }

    @Test
    void unsupportedMethodOnMovieId_returns405() throws Exception {
        HttpResponse<String> response = request("POST", "/movies/1", "{}", CT_JSON);
        assertError(response, 405);
        assertEquals("GET, DELETE", response.headers().firstValue("Allow").orElse(""));
    }

    @Test
    void unknownPath_returns404Json() throws Exception {
        assertError(get("/unknown"), 404);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return request("GET", path, null, null);
    }

    private HttpResponse<String> post(String body, String contentType) throws Exception {
        return request("POST", "/movies", body, contentType);
    }

    private HttpResponse<String> request(String method, String path, String body,
                                         String contentType) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(BASE + path))
                .timeout(Duration.ofSeconds(5));
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        HttpRequest.BodyPublisher publisher = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8);
        return client.send(builder.method(method, publisher).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String movieJson(String title, int year) {
        JsonObject json = new JsonObject();
        json.addProperty("title", title);
        json.addProperty("year", year);
        return gson.toJson(json);
    }

    private Movie add(String title, int year) throws Exception {
        HttpResponse<String> response = post(movieJson(title, year), CT_JSON);
        assertJsonStatus(response, 201);
        return gson.fromJson(response.body(), Movie.class);
    }

    private List<Movie> movies(HttpResponse<String> response) {
        return gson.fromJson(response.body(), new ListOfMoviesTypeToken().getType());
    }

    private void assertJsonStatus(HttpResponse<String> response, int status) {
        assertEquals(status, response.statusCode());
        assertEquals(CT_JSON, response.headers().firstValue("Content-Type").orElse(""));
    }

    private ErrorResponse assertError(HttpResponse<String> response, int status) {
        assertJsonStatus(response, status);
        ErrorResponse error = gson.fromJson(response.body(), ErrorResponse.class);
        assertNotNull(error);
        assertNotNull(error.getError());
        assertFalse(error.getError().isBlank());
        return error;
    }

    private void assertValidationError(HttpResponse<String> response, String field) {
        ErrorResponse error = assertError(response, 422);
        assertNotNull(error.getDetails());
        assertTrue(error.getDetails().stream().anyMatch(detail -> detail.contains(field)));
        assertTrue(store.getAll().isEmpty());
    }
}
