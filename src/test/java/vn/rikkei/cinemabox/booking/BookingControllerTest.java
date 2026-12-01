package vn.rikkei.cinemabox.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.rikkei.cinemabox.movie.Movie;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.Room;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest
@AutoConfigureMockMvc
class BookingControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private BookingRepository bookingRepository;

    private Showtime createTestShowtime(long price, int availableSeats) {
        Movie movie = movieRepository.findById(1L).orElseThrow();
        Room room = roomRepository.findById(1L).orElseThrow();
        Showtime showtime = new Showtime();
        showtime.setMovie(movie);
        showtime.setRoom(room);
        showtime.setStartTime(LocalDateTime.of(2026, 12, 20, 19, 0));
        showtime.setPrice(price);
        showtime.setAvailableSeats(availableSeats);
        return showtimeRepository.saveAndFlush(showtime);
    }

    @Test
    void datVeThanhCongKhachStandardVaTruGhe() throws Exception {
        Showtime showtime = createTestShowtime(100_000L, 10);
        BookingRequest request = new BookingRequest(2L, showtime.getId(), 3); // customer 2 = STANDARD

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(2))
                .andExpect(jsonPath("$.showtimeId").value(showtime.getId()))
                .andExpect(jsonPath("$.quantity").value(3))
                .andExpect(jsonPath("$.totalAmount").value(300_000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty());

        Showtime updated = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertThat(updated.getAvailableSeats()).isEqualTo(7);
    }

    @Test
    void datVeThanhCongKhachGoldGiam5PhanTramLamTronXuong() throws Exception {
        // 105 * 95 / 100 = 99.75 -> làm tròn xuống 99
        Showtime showtime = createTestShowtime(105L, 5);
        BookingRequest request = new BookingRequest(1L, showtime.getId(), 1); // customer 1 = GOLD

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(99))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void khongTonTaiCustomerTra404() throws Exception {
        BookingRequest request = new BookingRequest(99999L, 1L, 1);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void khongTonTaiShowtimeTra404() throws Exception {
        BookingRequest request = new BookingRequest(1L, 99999L, 1);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void khongDuGheTra409VaKhongThayDoiDuLieu() throws Exception {
        Showtime showtime = createTestShowtime(80_000L, 2);
        long bookingsBefore = bookingRepository.count();
        BookingRequest request = new BookingRequest(2L, showtime.getId(), 3);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        Showtime unchanged = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertThat(unchanged.getAvailableSeats()).isEqualTo(2);
        assertThat(bookingRepository.count()).isEqualTo(bookingsBefore);
    }

    @Test
    void soLuongVeKhongHopLeTra400() throws Exception {
        BookingRequest zeroQty = new BookingRequest(1L, 1L, 0);
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(zeroQty)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        BookingRequest overQty = new BookingRequest(1L, 1L, 6);
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(overQty)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void thanhToanThatBaiTra402VaRollbackToanBo() throws Exception {
        // 5 * 250_000 = 1_250_000 > 1_000_000 (hạn mức FakePaymentGateway)
        Showtime showtime = createTestShowtime(250_000L, 10);
        long bookingsBefore = bookingRepository.count();
        BookingRequest request = new BookingRequest(2L, showtime.getId(), 5);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        Showtime rolledBack = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertThat(rolledBack.getAvailableSeats()).isEqualTo(10);
        assertThat(bookingRepository.count()).isEqualTo(bookingsBefore);
    }

    @Test
    void datVeDongThoiKhongBanVuotSoGhe() throws Exception {
        Showtime showtime = createTestShowtime(50_000L, 5);
        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            Callable<Integer> task = () -> {
                readyLatch.countDown();
                startLatch.await();
                BookingRequest req = new BookingRequest(2L, showtime.getId(), 1);
                MvcResult result = mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(req)))
                        .andReturn();
                return result.getResponse().getStatus();
            };
            futures.add(executor.submit(task));
        }

        readyLatch.await();
        startLatch.countDown();

        int createdCount = 0;
        int conflictCount = 0;
        for (Future<Integer> future : futures) {
            int status = future.get();
            if (status == 201) {
                createdCount++;
            } else if (status == 409) {
                conflictCount++;
            }
        }
        executor.shutdown();

        assertThat(createdCount).isEqualTo(5);
        assertThat(conflictCount).isEqualTo(5);

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertThat(after.getAvailableSeats()).isZero();
    }
}
