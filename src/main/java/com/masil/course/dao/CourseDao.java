package com.masil.course.dao;

import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.masil.course.dto.CourseRow;
import com.masil.course.dto.CourseStopResponse;
import com.masil.course.dto.CourseStopWrite;
import com.masil.course.dto.CourseWrite;
import com.masil.course.dto.MyCourseResponse;

@Mapper
public interface CourseDao {
    void insertCourse(CourseWrite course);

    void insertStops(@Param("courseId") long courseId, @Param("stops") List<CourseStopWrite> stops);

    Optional<CourseRow> findCourse(@Param("courseId") long courseId);

    Optional<CourseRow> findCourseForUpdate(@Param("courseId") long courseId);

    List<CourseStopResponse> findStops(@Param("courseId") long courseId);

    boolean hasPublicLink(@Param("courseId") long courseId);

    int countLinkedPosts(@Param("courseId") long courseId);

    void updateCourse(@Param("courseId") long courseId, @Param("course") CourseWrite course);

    void deleteStops(@Param("courseId") long courseId);

    void deleteCourse(@Param("courseId") long courseId);

    List<MyCourseResponse> findMine(@Param("userId") long userId);
}
