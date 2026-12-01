package com.uhims.config;
import java.io.*;import java.sql.*;import java.util.*;
public final class DatabaseConnection {
 private DatabaseConnection(){}
 public static Connection open() throws SQLException {Properties p=new Properties();try(InputStream in=DatabaseConnection.class.getClassLoader().getResourceAsStream("config.properties")){if(in!=null)p.load(in);}catch(IOException e){throw new SQLException("Could not read config.properties",e);}String url=env("SUPABASE_DB_URL",p.getProperty("SUPABASE_DB_URL"));String user=env("SUPABASE_DB_USER",p.getProperty("SUPABASE_DB_USER"));String pass=env("SUPABASE_DB_PASSWORD",p.getProperty("SUPABASE_DB_PASSWORD"));if(url==null||user==null||pass==null)throw new SQLException("Configure SUPABASE_DB_URL, SUPABASE_DB_USER, SUPABASE_DB_PASSWORD (Session Pooler, port 5432, sslmode=require).");if(!url.contains("sslmode=require"))url+=(url.contains("?")?"&":"?")+"sslmode=require";return DriverManager.getConnection(url,user,pass);}
 private static String env(String k,String fallback){String v=System.getenv(k);return v==null||v.isBlank()?fallback:v;}
}
