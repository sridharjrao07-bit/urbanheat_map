package com.uhims.service;
import com.google.gson.*;import com.uhims.model.*;import java.net.*;import java.net.http.*;import java.time.*;import java.util.*;import java.util.concurrent.*;
public class WeatherApiService {
 public record Result(Location location,TemperatureReading reading,String error){}
 public static long successCount(List<Result> results){return results.stream().filter(r->r.reading()!=null).count();}
 private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
 public List<Result> fetch(List<Location> locations){List<CompletableFuture<Result>> tasks=locations.stream().map(l->CompletableFuture.supplyAsync(()->one(l))).toList();return tasks.stream().map(CompletableFuture::join).toList();}
 private Result one(Location l){try{String url="https://api.open-meteo.com/v1/forecast?latitude="+l.latitude()+"&longitude="+l.longitude()+"&current=temperature_2m&timezone=UTC";HttpRequest req=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).GET().build();HttpResponse<String> response=client.send(req,HttpResponse.BodyHandlers.ofString());if(response.statusCode()!=200)throw new IllegalStateException("HTTP "+response.statusCode());JsonObject cur=JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonObject("current");double temp=cur.get("temperature_2m").getAsDouble();Instant instant=LocalDateTime.parse(cur.get("time").getAsString()).toInstant(ZoneOffset.UTC);return new Result(l,new TemperatureReading(l.id(),temp,instant,"Open-Meteo API"),null);}catch(Exception e){return new Result(l,null,e.getMessage()==null?e.getClass().getSimpleName():e.getMessage());}}
}
