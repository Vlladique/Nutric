package ru.chumakov.nutric;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class PhotoApi {
    static boolean validBase(String value) {
        try {
            URI u = URI.create(value);
            return ("http".equals(u.getScheme()) || "https".equals(u.getScheme()))
                    && u.getHost()!=null && u.getUserInfo()==null
                    && u.getQuery()==null && u.getFragment()==null;
        } catch (IllegalArgumentException e) { return false; }
    }

    static List<String> recognize(String base,byte[] jpeg) throws Exception {
        if (!validBase(base)) throw new IOException("Некорректный адрес сервера");
        URI address=URI.create(base.replaceAll("/+$","")+"/recognize");
        HttpURLConnection conn=(HttpURLConnection)address.toURL().openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(35_000);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type","image/jpeg");
        conn.setDoOutput(true);
        conn.setFixedLengthStreamingMode(jpeg.length);
        try {
            try (OutputStream out=conn.getOutputStream()) { out.write(jpeg); }
            if (conn.getResponseCode()!=200) throw new IOException("Не удалось получить ответ");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(InputStream in=conn.getInputStream()) {
                byte[] buffer=new byte[2048];
                for(int size;(size=in.read(buffer))!=-1;) {
                    if (bytes.size()+size>64_000) throw new IOException("Слишком большой ответ");
                    bytes.write(buffer,0,size);
                }
            }
            JSONArray items=new JSONObject(new String(bytes.toByteArray(),StandardCharsets.UTF_8)).getJSONArray("foods");
            List<String> result=new ArrayList<>();
            for (int i=0;i<items.length()&&i<6;i++) {
                String label=items.getString(i).trim();
                if (!label.isEmpty() && label.length()<=100 && !result.contains(label)) result.add(label);
            }
            return result;
        } finally { conn.disconnect(); }
    }
}
