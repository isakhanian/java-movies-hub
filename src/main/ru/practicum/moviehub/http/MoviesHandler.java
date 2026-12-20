package ru.practicum.moviehub.http;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.sun.net.httpserver.HttpExchange;
import ru.practicum.moviehub.api.ErrorResponse;
import ru.practicum.moviehub.model.Movie;
import ru.practicum.moviehub.store.MoviesStore;

import java.io.IOException;
import java.io.StringReader;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;

public class MoviesHandler extends BaseHttpHandler {
    private static final String MOVIES_PATH = "/movies";
    private static final int MIN_YEAR = 1888;
    private static final int MAX_TITLE_LENGTH = 100;
    private final MoviesStore store;
    private final Gson gson = new Gson();

    public MoviesHandler(MoviesStore store) {
        this.store = store;
    }

    @Override
    public void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();

            if (MOVIES_PATH.equals(path)) {
                if ("GET".equals(method)) {
                    getMovies(ex);
                } else if ("POST".equals(method)) {
                    addMovie(ex);
                } else {
                    methodNotAllowed(ex, "GET, POST");
                }
            } else if (path.startsWith(MOVIES_PATH + "/")
                    && !path.substring(MOVIES_PATH.length() + 1).contains("/")
                    && path.length() > MOVIES_PATH.length() + 1) {
                if ("GET".equals(method) || "DELETE".equals(method)) {
                    handleMovieById(ex, path.substring(MOVIES_PATH.length() + 1), method);
                } else {
                    methodNotAllowed(ex, "GET, DELETE");
                }
            } else {
                sendError(ex, 404, "Эндпоинт не найден");
            }
        } finally {
            ex.close();
        }
    }

    private void getMovies(HttpExchange ex) throws IOException {
        String query = ex.getRequestURI().getRawQuery();
        if (query == null) {
            sendJson(ex, 200, gson.toJson(store.getAll()));
            return;
        }

        try {
            String[] parts = query.split("=", -1);
            if (parts.length != 2 || !"year".equals(URLDecoder.decode(parts[0], StandardCharsets.UTF_8))
                    || query.contains("&")) {
                throw new IllegalArgumentException();
            }
            int year = Integer.parseInt(URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            if (!validYear(year)) {
                throw new IllegalArgumentException();
            }
            sendJson(ex, 200, gson.toJson(store.findByYear(year)));
        } catch (IllegalArgumentException e) {
            sendError(ex, 400, "Некорректный параметр запроса — 'year'");
        }
    }

    private void addMovie(HttpExchange ex) throws IOException {
        if (!isJsonContentType(ex.getRequestHeaders().getFirst("Content-Type"))) {
            sendError(ex, 415, "Неподдерживаемый тип содержимого");
            return;
        }

        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        JsonElement element;
        try (JsonReader reader = new JsonReader(new StringReader(body))) {
            reader.setLenient(false);
            element = gson.getAdapter(JsonElement.class).read(reader);
            if (element == null || !element.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IllegalArgumentException("Ожидается один JSON-объект");
            }
        } catch (IOException | IllegalArgumentException | IllegalStateException | JsonParseException e) {
            sendError(ex, 400, "Некорректный JSON");
            return;
        }

        JsonObject data = element.getAsJsonObject();
        List<String> details = new ArrayList<>();
        JsonElement titleElement = data.get("title");
        String title = null;
        if (titleElement != null && titleElement.isJsonPrimitive()
                && titleElement.getAsJsonPrimitive().isString()) {
            title = titleElement.getAsString();
        }
        if (title == null || title.isBlank()) {
            details.add("название не должно быть пустым");
        } else if (title.length() > MAX_TITLE_LENGTH) {
            details.add("название не должно превышать 100 символов");
        }

        JsonElement yearElement = data.get("year");
        Integer year = readYear(yearElement);
        if (year == null || !validYear(year)) {
            details.add("год должен быть между " + MIN_YEAR + " и " + maxYear());
        }

        if (!details.isEmpty()) {
            sendJson(ex, 422, gson.toJson(new ErrorResponse("Ошибка валидации", details)));
            return;
        }

        Movie movie = store.add(title, year);
        sendJson(ex, 201, gson.toJson(movie));
    }

    private Integer readYear(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        try {
            return value.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return null;
        }
    }

    private boolean validYear(int year) {
        return year >= MIN_YEAR && year <= maxYear();
    }

    private int maxYear() {
        return Year.now().getValue() + 1;
    }

    private boolean isJsonContentType(String contentType) {
        if (contentType == null) {
            return false;
        }
        String[] parts = contentType.split(";", -1);
        if (!"application/json".equalsIgnoreCase(parts[0].trim())) {
            return false;
        }
        for (int i = 1; i < parts.length; i++) {
            String[] parameter = parts[i].trim().split("=", 2);
            if ("charset".equalsIgnoreCase(parameter[0].trim())) {
                if (parameter.length != 2) {
                    return false;
                }
                String charset = parameter[1].trim().replace("\"", "");
                if (!"UTF-8".equalsIgnoreCase(charset)) {
                    return false;
                }
            }
        }
        return true;
    }

    private void handleMovieById(HttpExchange ex, String idValue, String method) throws IOException {
        int id;
        try {
            id = Integer.parseInt(idValue);
        } catch (NumberFormatException e) {
            sendError(ex, 400, "Некорректный ID");
            return;
        }
        if ("DELETE".equals(method)) {
            if (store.delete(id)) {
                sendNoContent(ex);
            } else {
                sendError(ex, 404, "Фильм не найден");
            }
        } else {
            Movie movie = store.getById(id);
            if (movie == null) {
                sendError(ex, 404, "Фильм не найден");
            } else {
                sendJson(ex, 200, gson.toJson(movie));
            }
        }
    }

    private void sendError(HttpExchange ex, int status, String message) throws IOException {
        sendJson(ex, status, gson.toJson(new ErrorResponse(message)));
    }

    private void methodNotAllowed(HttpExchange ex, String allowedMethods) throws IOException {
        ex.getResponseHeaders().set("Allow", allowedMethods);
        sendError(ex, 405, "Метод не поддерживается");
    }
}
