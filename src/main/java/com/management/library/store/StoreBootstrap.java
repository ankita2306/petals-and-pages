package com.management.library.store;

import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import static com.management.library.store.Domain.*;

@Component
public class StoreBootstrap implements ApplicationRunner {
    private final EntityManager em;
    private final StoreService store;
    private final StoreConfig.Settings settings;
    private final PasswordEncoder passwords;
    public StoreBootstrap(EntityManager em, StoreService store, StoreConfig.Settings settings, PasswordEncoder passwords) {
        this.em = em; this.store = store; this.settings = settings; this.passwords = passwords;
    }
    @Override @Transactional
    public void run(ApplicationArguments arguments) {
        if (Boolean.parseBoolean(settings.text("demo")) && settings.text("razorpay-key").startsWith("rzp_live_")) {
            throw new IllegalStateException("Live payments cannot be enabled with the demo catalogue.");
        }
        if (settings.configured("admin-email", "admin-password")) {
            String email = settings.text("admin-email").strip().toLowerCase(Locale.ROOT);
            String password = settings.text("admin-password");
            if (!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+") || password.length() < 16 ||
                password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
                throw new IllegalStateException("Use a valid ADMIN_EMAIL and an ADMIN_PASSWORD of 16 characters to 72 UTF-8 bytes.");
            }
            var existing = em.createQuery("from Customer where email = :email", Customer.class).setParameter("email", email).getResultList();
            if (existing.isEmpty()) {
                Customer admin = new Customer(); admin.email = email; admin.name = "Store owner";
                admin.password = passwords.encode(password); admin.role = "ADMIN"; em.persist(admin);
            } else if (!existing.getFirst().role.equals("ADMIN")) {
                throw new IllegalStateException("ADMIN_EMAIL belongs to a customer; choose a different bootstrap admin email.");
            }
        }
        if (Boolean.parseBoolean(settings.text("demo")) &&
            em.createQuery("select count(p) from Product p", Long.class).getSingleResult() == 0) {
            book("The Secret Garden", "Frances Hodgson Burnett", "Comfort reads",
                "A locked garden, an unexpected friendship, and the quiet magic of growing things.", 29900, 1200, "sage");
            book("Pride and Prejudice", "Jane Austen", "Romance",
                "Wit, first impressions and a love story that rewards a second look.", 34900, 1500, "rose");
            book("A Room of One's Own", "Virginia Woolf", "Ideas & essays",
                "A thoughtful companion for conversations about creativity, independence and space.", 24900, 1000, "ochre");
            book("Little Women", "Louisa May Alcott", "Comfort reads",
                "Four sisters finding their way through ambition, family and everyday joys.", 39900, 1500, "lavender");
            book("The Adventures of Sherlock Holmes", "Arthur Conan Doyle", "Mystery",
                "Ingenious puzzles for an afternoon of observation, deduction and one more chapter.", 34900, 1200, "sage");
            book("The Wonderful Wizard of Oz", "L. Frank Baum", "Young readers",
                "Follow a yellow brick road into an imaginative world of friendship and courage.", 27900, 1000, "ochre");
            book("Siddhartha", "Hermann Hesse", "Mindful living",
                "A reflective journey through searching, listening and finding a path of one's own.", 29900, 1200, "cream");
            book("Anne of Green Gables", "L. M. Montgomery", "Comfort reads",
                "An imaginative newcomer brings colour and possibility to a little island community.", 39900, 1500, "rose");
            flower("The Sunday Bunch", Kind.BOUQUET, "Everyday joy", "A loose, garden-inspired bouquet in soft seasonal colours. Wrapped without plastic.", 89900, "rose");
            flower("A Little Sunshine", Kind.BOUQUET, "Celebrations", "A bright seasonal bouquet for small wins and big-hearted thank-yous.", 119900, "ochre");
            flower("Market Stems", Kind.FLOWER, "Fresh stems", "A small bunch of seasonal stems for your desk, reading corner or favourite vase.", 34900, "sage");
            flower("Just Because", Kind.BOUQUET, "Gifting", "A softly gathered bouquet, finished with a handwritten version of your gift message.", 149900, "lavender");
        }
        store.prepareSlots();
    }
    private void book(String title, String author, String genre, String description, long price, long rent, String colour) {
        Product p = product(title, genre, description, price, colour); p.kind = Kind.BOOK;
        p.author = author; p.rentalDailyPaise = rent; p.rentalStock = 4; em.persist(p);
    }
    private void flower(String title, Kind kind, String genre, String description, long price, String colour) {
        Product p = product(title, genre, description, price, colour); p.kind = kind; p.author = "The flower counter"; em.persist(p);
    }
    private Product product(String title, String genre, String description, long price, String colour) {
        Product p = new Product(); p.title = title; p.genre = genre; p.description = description;
        p.pricePaise = price; p.stock = 12; p.colour = colour; return p;
    }
    @Scheduled(fixedDelay = 60000)
    public void expireReservations() { store.expiredOrders().forEach(store::expire); }
    @Scheduled(cron = "0 5 0 * * *", zone = "Asia/Kolkata")
    public void extendReadingCalendar() { store.prepareSlots(); }
}
