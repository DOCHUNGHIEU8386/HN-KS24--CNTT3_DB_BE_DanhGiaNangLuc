SELECT
    m.title AS title,
    r.name AS room_name,
    s.start_time AS start_time
FROM showtimes s
         JOIN movies m ON s.movie_id = m.id
         JOIN rooms r ON s.room_id = r.id
WHERE m.genre = 'ACTION'
  AND s.start_time >= '2026-12-04 00:00:00'
  AND s.start_time < '2026-12-07 00:00:00'
ORDER BY s.start_time ASC, r.name ASC;