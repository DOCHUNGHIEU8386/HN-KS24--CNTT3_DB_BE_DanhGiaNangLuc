SELECT
    CAST(s.start_time AS DATE) AS ngay,
    COUNT(b.id) AS so_luot_dat,
    SUM(b.total_amount) AS doanh_thu
FROM bookings b
         JOIN showtimes s ON b.showtime_id = s.id
WHERE b.status = 'CONFIRMED'
GROUP BY CAST(s.start_time AS DATE)
ORDER BY ngay ASC;