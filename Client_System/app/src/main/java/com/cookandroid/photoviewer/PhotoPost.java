package com.cookandroid.photoviewer;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

public class PhotoPost {
    public final long id;
    public final long authorId;
    public final String title;
    public final String text;
    public final String publishedDate;
    public final String imageUrl;
    public final Bitmap image;
    public final String sourceType;
    private final String latestSeenAt;
    public final List<Sighting> objects = new ArrayList<>();

    public PhotoPost(long id, long authorId, String title, String text,
                     String publishedDate, String imageUrl, Bitmap image,
                     String sourceType, String latestSeenAt, JSONArray metadata) throws JSONException {
        this.id = id;
        this.authorId = authorId;
        this.title = title;
        this.text = text;
        this.publishedDate = publishedDate;
        this.imageUrl = imageUrl;
        this.image = image;
        this.sourceType = sourceType;
        this.latestSeenAt = latestSeenAt;
        if (metadata != null) {
            for (int i = 0; i < metadata.length(); i++) {
                JSONObject item = metadata.getJSONObject(i);
                objects.add(new Sighting(item.getString("object_class"),
                        item.getString("last_seen_at"), item.getJSONArray("boxes")));
            }
        }
    }

    public static class Sighting {
        public final String objectClass;
        public final String seenAt;
        public final List<float[]> boxes = new ArrayList<>();

        Sighting(String objectClass, String seenAt, JSONArray coordinates) throws JSONException {
            this.objectClass = objectClass;
            this.seenAt = seenAt;
            for (int i = 0; i < coordinates.length(); i++) {
                JSONArray box = coordinates.getJSONArray(i);
                boxes.add(new float[]{(float) box.getDouble(0), (float) box.getDouble(1),
                        (float) box.getDouble(2), (float) box.getDouble(3)});
            }
        }
    }

    private Sighting findObject(String objectClass) {
        for (Sighting object : objects) {
            if (object.objectClass.equals(objectClass)) return object;
        }
        return null;
    }

    public String lastSeenAt(String objectClass) {
        Sighting object = findObject(objectClass);
        if (object != null) return object.seenAt;
        return latestSeenAt.isEmpty() || latestSeenAt.equals("null") ? publishedDate : latestSeenAt;
    }

    public String sourceLabel() {
        return sourceType.equals("cctv") ? "CCTV" : sourceType.equals("phone") ? "Phone Camera" : "기존 기록";
    }

    public String formattedSeenAt(String objectClass) {
        String date = lastSeenAt(objectClass);
        try {
            return OffsetDateTime.parse(date).atZoneSameInstant(ZoneId.of("Asia/Seoul"))
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } catch (DateTimeParseException error) {
            return date;
        }
    }

    public Bitmap highlightedImage(String objectClass) {
        Sighting object = findObject(objectClass);
        if (object == null || object.boxes.isEmpty()) return image;
        // Draw on a temporary copy; the shared server image and original bitmap stay clean.
        Bitmap highlighted = image.copy(Bitmap.Config.ARGB_8888, true);
        Canvas canvas = new Canvas(highlighted);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.rgb(0, 200, 83));
        paint.setStrokeWidth(Math.max(2f, image.getWidth() / 300f));
        paint.setTextSize(Math.max(16f, image.getWidth() / 40f));
        for (float[] box : object.boxes) {
            float x1 = box[0] * image.getWidth();
            float y1 = box[1] * image.getHeight();
            float x2 = box[2] * image.getWidth();
            float y2 = box[3] * image.getHeight();
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawRect(x1, y1, x2, y2, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawText(objectClass, x1, Math.max(paint.getTextSize(), y1 - 6), paint);
        }
        return highlighted;
    }
}
