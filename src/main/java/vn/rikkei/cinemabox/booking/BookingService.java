package vn.rikkei.cinemabox.booking;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.payment.PaymentGateway;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@Service
public class BookingService {

    private static final String GOLD_LEVEL = "GOLD";
    private static final String STATUS_CONFIRMED = "CONFIRMED";

    private final BookingRepository bookingRepository;
    private final CustomerRepository customerRepository;
    private final ShowtimeRepository showtimeRepository;
    private final PaymentGateway paymentGateway;

    public BookingService(
            BookingRepository bookingRepository,
            CustomerRepository customerRepository,
            ShowtimeRepository showtimeRepository,
            PaymentGateway paymentGateway) {
        this.bookingRepository = bookingRepository;
        this.customerRepository = customerRepository;
        this.showtimeRepository = showtimeRepository;
        this.paymentGateway = paymentGateway;
    }

    /**
     * Đặt vé trong một transaction:
     * 1. Kiểm tra khách hàng tồn tại.
     * 2. Khóa bi quan dòng showtime (SELECT ... FOR UPDATE) và trừ ghế có điều kiện tại DB.
     * 3. Tính tiền (giảm 5% làm tròn xuống cho hạng GOLD) và gọi cổng thanh toán.
     *    Nếu thanh toán ném PaymentFailedException, transaction tự động rollback phần trừ ghế.
     * 4. Lưu booking trạng thái CONFIRMED kèm paymentRef.
     */
    @Transactional
    public BookingResponse createBooking(BookingRequest request) {
        Customer customer = customerRepository.findById(request.customerId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy khách hàng id=" + request.customerId()));

        Showtime showtime = showtimeRepository.findByIdForUpdate(request.showtimeId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy suất chiếu id=" + request.showtimeId()));

        int quantity = request.quantity();
        if (showtime.getAvailableSeats() < quantity) {
            throw new NotEnoughSeatsException("Không đủ ghế trống cho suất chiếu id=" + showtime.getId());
        }

        int updatedRows = showtimeRepository.deductSeatsIfAvailable(showtime.getId(), quantity);
        if (updatedRows == 0) {
            throw new NotEnoughSeatsException("Không đủ ghế trống cho suất chiếu id=" + showtime.getId());
        }

        long totalAmount = calculateTotalAmount(showtime.getPrice(), quantity, customer.getMemberLevel());
        String paymentRef = paymentGateway.charge(customer.getId(), totalAmount);

        Booking booking = new Booking();
        booking.setCustomer(customer);
        booking.setShowtime(showtime);
        booking.setQuantity(quantity);
        booking.setTotalAmount(totalAmount);
        booking.setStatus(STATUS_CONFIRMED);
        booking.setPaymentRef(paymentRef);

        Booking saved = bookingRepository.save(booking);
        return BookingResponse.from(saved);
    }

    private long calculateTotalAmount(long unitPrice, int quantity, String memberLevel) {
        long rawAmount = unitPrice * quantity;
        if (GOLD_LEVEL.equalsIgnoreCase(memberLevel)) {
            return (rawAmount * 95) / 100;
        }
        return rawAmount;
    }
}
