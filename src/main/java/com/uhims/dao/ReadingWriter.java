package com.uhims.dao;
import com.uhims.model.TemperatureReading;import java.sql.SQLException;
@FunctionalInterface public interface ReadingWriter {void add(TemperatureReading reading)throws SQLException;default boolean exists(long locationId,java.time.Instant recordedAt)throws SQLException{return false;}}
