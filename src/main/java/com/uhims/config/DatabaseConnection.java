package com.uhims.config;
import java.io.*;import java.nio.file.*;import java.sql.*;import java.util.*;
public final class DatabaseConnection {
 private DatabaseConnection(){}
 public static Connection open() throws SQLException {
  Properties p=new Properties();
  try(InputStream in=DatabaseConnection.class.getClassLoader().getResourceAsStream("config.properties")){if(in!=null)p.load(in);}catch(IOException e){throw new SQLException("Could not read config.properties",e);}
  Map<String,String> dotEnv=loadDotEnv(Path.of(".env"));
  String url=resolve("SUPABASE_DB_URL",dotEnv,p);
  String user=resolve("SUPABASE_DB_USER",dotEnv,p);
  String pass=resolve("SUPABASE_DB_PASSWORD",dotEnv,p);
  if(url==null||user==null||pass==null)throw new SQLException("Configure SUPABASE_DB_URL, SUPABASE_DB_USER, SUPABASE_DB_PASSWORD (Session Pooler, port 5432, sslmode=require).");
  if(!url.contains("sslmode=require"))url+=(url.contains("?")?"&":"?")+"sslmode=require";
  return DriverManager.getConnection(url,user,pass);
 }
 private static String resolve(String k,Map<String,String> dotEnv,Properties p){
  String v=System.getenv(k);
  if(v!=null&&!v.isBlank())return v;
  String e=dotEnv.get(k);
  if(e!=null&&!e.isBlank())return e;
  String prop=p.getProperty(k);
  return prop!=null&&!prop.isBlank()?prop:null;
 }
 private static Map<String,String> loadDotEnv(Path path) throws SQLException {
  Map<String,String> map=new HashMap<>();
  if(!Files.isRegularFile(path))return map;
  try{
   for(String raw:Files.readAllLines(path)){
    String line=raw.strip();
    if(line.isEmpty()||line.startsWith("#"))continue;
    if(line.startsWith("export "))line=line.substring(7).stripLeading();
    int eq=line.indexOf('=');
    if(eq<=0)continue;
    String key=line.substring(0,eq).strip();
    String val=line.substring(eq+1).strip();
    if(val.length()>=2&&((val.startsWith("\"")&&val.endsWith("\""))||(val.startsWith("'")&&val.endsWith("'")))){
     val=val.substring(1,val.length()-1);
    }
    map.put(key,val);
   }
  }catch(IOException e){throw new SQLException("Could not read .env",e);}
  return map;
 }
}
