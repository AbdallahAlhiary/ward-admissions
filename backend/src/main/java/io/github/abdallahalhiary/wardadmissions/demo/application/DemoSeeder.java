package io.github.abdallahalhiary.wardadmissions.demo.application;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.DischargePatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.TransferPatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
import io.github.abdallahalhiary.wardadmissions.auth.domain.PasswordPolicy;
import io.github.abdallahalhiary.wardadmissions.patient.application.RegisterPatient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Sex;
import io.github.abdallahalhiary.wardadmissions.procedure.application.OrderProcedure;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.OrderStatus;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.RoomId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;

/**
 * Writes a small, entirely fictional hospital with two weeks of history, through the ordinary use cases. The history
 * is generated from a fixed seed relative to "now", so every reset produces the same pattern: patients currently
 * admitted, some waiting to be admitted, procedures done, cancelled, pending and overdue, and enough discharges for
 * the reports to show something.
 *
 * <p>Nothing here is real: names are invented, there are no national ids, phone numbers or addresses, and the demo
 * accounts are the only ones that can sign in.
 */
public final class DemoSeeder {

    public static final String ADMIN = "demo.admin";
    public static final String DOCTOR = "demo.doctor";
    public static final String NURSE = "demo.nurse";

    static final int HISTORY_DAYS = 14;

    /** Registered patients who are never admitted in the seeded history. */
    static final int ALWAYS_WAITING = 3;

    private static final long SEED = 20_261_208L;

    private static final List<String[]> PATIENTS = List.of(
            new String[] {"Hala", "Sweidan", "F"},
            new String[] {"Tariq", "Bawab", "M"},
            new String[] {"Mira", "Odat", "F"},
            new String[] {"Jad", "Kanaan", "M"},
            new String[] {"Salma", "Hijazi", "F"},
            new String[] {"Fares", "Dabbas", "M"},
            new String[] {"Leen", "Masri", "F"},
            new String[] {"Hamza", "Qudah", "M"},
            new String[] {"Dana", "Shami", "F"},
            new String[] {"Yousef", "Akel", "M"},
            new String[] {"Noor", "Zoubi", "F"},
            new String[] {"Khaled", "Rimawi", "M"},
            new String[] {"Rasha", "Nabulsi", "F"},
            new String[] {"Adam", "Tell", "M"},
            new String[] {"Joud", "Halaseh", "F"},
            new String[] {"Bassel", "Fakhoury", "M"},
            new String[] {"Lama", "Saadeh", "F"},
            new String[] {"Zaid", "Hourani", "M"},
            new String[] {"Ruba", "Khouri", "F"},
            new String[] {"Majd", "Sharif", "M"},
            new String[] {"Sara", "Jaber", "F"},
            new String[] {"Anas", "Tawil", "M"},
            new String[] {"Hiba", "Asfour", "F"},
            new String[] {"Omar", "Bitar", "M"},
            new String[] {"Yasmin", "Dajani", "F"},
            new String[] {"Ibrahim", "Saleh", "M"},
            new String[] {"Razan", "Amro", "F"},
            new String[] {"Karam", "Halabi", "M"},
            new String[] {"Tala", "Mufti", "F"},
            new String[] {"Wael", "Nimri", "M"},
            new String[] {"Aya", "Darwish", "F"},
            new String[] {"Samer", "Kilani", "M"});

    private static final String[][] CATALOGUE = {
        {"BLOOD-CBC", "Full blood count"},
        {"BLOOD-UE", "Urea and electrolytes"},
        {"XRAY-CHEST", "Chest X-ray"},
        {"ECG-12", "12-lead ECG"},
        {"US-ABDO", "Abdominal ultrasound"},
        {"OBS-4H", "Observations every 4 hours"},
        {"WOUND-DRESS", "Wound dressing change"},
        {"PHYSIO", "Physiotherapy review"}
    };

    private static final String[] MED_REASONS = {
        "Community-acquired pneumonia",
        "Exacerbation of COPD",
        "Uncontrolled blood sugar",
        "Chest pain for observation",
        "Cellulitis of the lower leg",
        "Dehydration and acute kidney injury"
    };
    private static final String[] SURG_REASONS = {
        "Appendicitis", "Gallstones", "Small bowel obstruction", "Elective hernia repair", "Wound infection"
    };

    private final DemoServices s;

    public DemoSeeder(DemoServices services) {
        this.s = services;
    }

    /** The accounts that can sign in, with the role each demonstrates. */
    public static List<DemoAccount> accounts() {
        return List.of(
                new DemoAccount(ADMIN, "ADMIN", "Runs wards, beds, staff and the catalogue; sees statistics only"),
                new DemoAccount(DOCTOR, "DOCTOR", "Dr Sana Khatib, General Medicine: admits, orders, discharges"),
                new DemoAccount(NURSE, "NURSE", "Nadia Barakat, General Medicine: worklist, transfers, records"));
    }

    /**
     * Seeds an empty database. Must run inside one transaction with the wipe, and must not throw a rule violation
     * part-way (that would mark the shared transaction for rollback), so every choice below is checked first.
     *
     * @return the demo administrator, who is recorded as the actor of the reset
     */
    public StaffId seed(String password, Instant now, ZoneId zone) {
        PasswordPolicy.check("demo password", password, DOCTOR);
        Instant origin = LocalDate.ofInstant(now, zone)
                .minusDays(HISTORY_DAYS)
                .atStartOfDay(zone)
                .toInstant();
        Random random = new Random(SEED);
        at(origin.minus(Duration.ofHours(4)));

        StaffMember adminMember = StaffMember.create(ADMIN, "Demo Administrator", Role.ADMIN);
        s.staffRepository().insert(adminMember);
        StaffId admin = adminMember.id();
        signInWith(admin, password);

        WardId med = s.wards().createWard(admin, "MED", "General Medicine");
        WardId surg = s.wards().createWard(admin, "SURG", "General Surgery");
        Map<WardId, List<BedId>> beds = new HashMap<>();
        beds.put(med, addBeds(admin, med, "M", new String[] {"Room 1", "Room 2", "Room 3"}, 4));
        beds.put(surg, addBeds(admin, surg, "S", new String[] {"Room 4", "Room 5"}, 4));
        BedId broken = beds.get(surg).removeLast();
        s.wards().takeBedOutOfService(admin, broken, 0, "Bed rail awaiting repair");
        for (String[] type : CATALOGUE) {
            s.catalog().define(admin, type[0], type[1]);
        }

        StaffId doctor = s.staff().create(admin, DOCTOR, "Dr Sana Khatib", Role.DOCTOR);
        StaffId nurse = s.staff().create(admin, NURSE, "Nadia Barakat", Role.NURSE);
        StaffId surgeon = s.staff().create(admin, "f.mansour", "Dr Fadi Mansour", Role.DOCTOR);
        StaffId surgNurse = s.staff().create(admin, "r.yousef", "Reem Yousef", Role.NURSE);
        s.staff().assignToWard(admin, doctor, 0, med);
        s.staff().assignToWard(admin, nurse, 0, med);
        s.staff().assignToWard(admin, surgeon, 0, surg);
        s.staff().assignToWard(admin, surgNurse, 0, surg);
        signInWith(doctor, password);
        signInWith(nurse, password);

        Map<WardId, StaffId> doctorOf = Map.of(med, doctor, surg, surgeon);
        Map<WardId, StaffId> nurseOf = Map.of(med, nurse, surg, surgNurse);

        at(origin.minus(Duration.ofHours(2)));
        List<PatientId> patients = new ArrayList<>();
        for (String[] p : PATIENTS) {
            LocalDate born = LocalDate.of(1940 + random.nextInt(65), 1 + random.nextInt(12), 1 + random.nextInt(28));
            patients.add(s.patients()
                    .register(
                            nurse,
                            IdempotencyKey.random(),
                            new RegisterPatient(
                                    p[0], p[1], born, p[2].equals("F") ? Sex.FEMALE : Sex.MALE, null, false)));
        }

        new History(random, origin, now, zone, beds, doctorOf, nurseOf, med, surg).play(patients);
        at(now);
        return admin;
    }

    private void signInWith(StaffId id, String password) {
        s.credentials().setPassword(id, s.hasher().hash(password), s.clock().instant(), false);
        s.credentials().markSystemManaged(id);
    }

    private List<BedId> addBeds(StaffId admin, WardId ward, String prefix, String[] rooms, int perRoom) {
        List<BedId> beds = new ArrayList<>();
        int n = 1;
        for (String name : rooms) {
            RoomId room = s.wards().addRoom(admin, ward, name);
            for (int i = 0; i < perRoom; i++) {
                beds.add(s.wards().addBed(admin, room, prefix + "-" + n++));
            }
        }
        return beds;
    }

    private void at(Instant instant) {
        s.clock().set(instant);
    }

    /** Plays two weeks of events in time order, up to now. Events due after now simply have not happened yet. */
    private final class History {

        private final Random random;
        private final Instant origin;
        private final Instant now;
        private final ZoneId zone;
        private final Map<WardId, Set<BedId>> free = new HashMap<>();
        private final Map<WardId, StaffId> doctorOf;
        private final Map<WardId, StaffId> nurseOf;
        private final WardId med;
        private final WardId surg;
        private final PriorityQueue<Event> queue =
                new PriorityQueue<>(Comparator.comparing(Event::at).thenComparing(Event::order));
        private final Map<Integer, AdmissionId> admissionOf = new HashMap<>();
        private int sequence;

        History(
                Random random,
                Instant origin,
                Instant now,
                ZoneId zone,
                Map<WardId, List<BedId>> beds,
                Map<WardId, StaffId> doctorOf,
                Map<WardId, StaffId> nurseOf,
                WardId med,
                WardId surg) {
            this.random = random;
            this.origin = origin;
            this.now = now.minus(Duration.ofMinutes(1));
            this.zone = zone;
            beds.forEach((ward, list) -> free.put(ward, new LinkedHashSet<>(list)));
            this.doctorOf = doctorOf;
            this.nurseOf = nurseOf;
            this.med = med;
            this.surg = surg;
        }

        void play(List<PatientId> patients) {
            // Admissions spread over the two weeks and a little beyond. The last few patients are registered but
            // never admitted, so a doctor always finds someone waiting, whatever the time of day of the reset.
            long spanHours = (HISTORY_DAYS + 1) * 24L;
            int waiting = patients.size() - ALWAYS_WAITING;
            for (int i = 0; i < patients.size(); i++) {
                Instant admit = origin.plus(Duration.ofHours(spanHours * i / patients.size() + 8 + random.nextInt(4)));
                WardId ward = i % 3 == 2 ? surg : med;
                int stayHours = 30 + random.nextInt(130);
                if (i < waiting) {
                    add(admit, new Admit(i, patients.get(i), ward, stayHours));
                }
            }
            while (!queue.isEmpty() && !queue.peek().at().isAfter(now)) {
                Event event = queue.poll();
                at(event.at());
                event.action().run();
            }
        }

        private record Event(Instant at, int order, Runnable action) {}

        private void add(Instant when, Runnable action) {
            queue.add(new Event(when, sequence++, action));
        }

        private final class Admit implements Runnable {
            private final int index;
            private final PatientId patient;
            private final WardId ward;
            private final int stayHours;

            Admit(int index, PatientId patient, WardId ward, int stayHours) {
                this.index = index;
                this.patient = patient;
                this.ward = ward;
                this.stayHours = stayHours;
            }

            @Override
            public void run() {
                BedId bed = take(ward);
                if (bed == null) {
                    return; // the ward is full: this patient waits, as some do in the demo
                }
                Instant admittedAt = s.clock().instant();
                String[] reasons = ward.equals(med) ? MED_REASONS : SURG_REASONS;
                AdmissionId admission = s.admissions()
                        .admit(
                                doctorOf.get(ward),
                                IdempotencyKey.random(),
                                new AdmitPatient(
                                        patient,
                                        ward,
                                        bed,
                                        doctorOf.get(ward),
                                        reasons[random.nextInt(reasons.length)],
                                        LocalDate.ofInstant(admittedAt.plus(Duration.ofHours(stayHours)), zone)
                                                .plusDays(1)));
                admissionOf.put(index, admission);
                Instant leaves = admittedAt.plus(Duration.ofHours(stayHours));
                int orders = 1 + random.nextInt(3);
                for (int o = 0; o < orders; o++) {
                    add(
                            admittedAt.plus(Duration.ofMinutes(30 + random.nextInt(stayHours * 50))),
                            () -> order(admission));
                }
                if (ward.equals(med) && random.nextInt(5) == 0) {
                    add(admittedAt.plus(Duration.ofHours(stayHours / 2)), () -> transfer(admission));
                }
                add(leaves, () -> discharge(admission));
            }
        }

        private void order(AdmissionId id) {
            Admission admission = admission(id);
            if (!admission.isActive()) {
                return;
            }
            String code = CATALOGUE[random.nextInt(CATALOGUE.length)][0];
            int roll = random.nextInt(10);
            Priority priority = roll == 0 ? Priority.STAT : roll < 4 ? Priority.URGENT : Priority.ROUTINE;
            Duration dueIn = switch (priority) {
                case STAT -> Duration.ofHours(1);
                case URGENT -> Duration.ofHours(4);
                case ROUTINE -> Duration.ofHours(24);
            };
            Instant orderedAt = s.clock().instant();
            ProcedureOrderId order = s.procedures()
                    .order(
                            admission.attendingDoctorId(),
                            IdempotencyKey.random(),
                            new OrderProcedure(id, code, priority, orderedAt.plus(dueIn), null));
            int outcome = random.nextInt(20);
            Duration delay = Duration.ofMinutes(20 + random.nextInt((int) dueIn.toMinutes() + 120));
            if (orderedAt.isAfter(now.minus(Duration.ofHours(36))) && outcome < 8) {
                return; // a share of the last day and a half's orders are still open, some of them overdue
            }
            if (outcome < 17) {
                add(orderedAt.plus(delay), () -> complete(id, order));
            } else if (outcome < 19) {
                add(orderedAt.plus(delay), () -> cancel(id, order));
            } // else it stays pending until discharge cancels it
        }

        private void complete(AdmissionId id, ProcedureOrderId orderId) {
            Admission admission = admission(id);
            ProcedureOrder order = order(orderId);
            if (!admission.isActive() || order.status() != OrderStatus.PENDING) {
                return;
            }
            s.procedures()
                    .complete(
                            nurseOf.get(admission.currentWard()),
                            IdempotencyKey.random(),
                            orderId,
                            order.version(),
                            "Done; no concerns raised");
        }

        private void cancel(AdmissionId id, ProcedureOrderId orderId) {
            Admission admission = admission(id);
            ProcedureOrder order = order(orderId);
            if (!admission.isActive() || order.status() != OrderStatus.PENDING) {
                return;
            }
            s.procedures()
                    .cancel(
                            admission.attendingDoctorId(),
                            IdempotencyKey.random(),
                            orderId,
                            order.version(),
                            "No longer clinically indicated");
        }

        private void transfer(AdmissionId id) {
            Admission admission = admission(id);
            if (!admission.isActive() || !admission.currentWard().equals(med)) {
                return;
            }
            BedId bed = take(surg);
            if (bed == null) {
                return;
            }
            BedId left = admission.currentBed();
            s.admissions()
                    .transfer(
                            admission.attendingDoctorId(),
                            IdempotencyKey.random(),
                            new TransferPatient(id, admission.version(), surg, bed, "Surgical opinion requested"));
            free.get(med).add(left);
        }

        private void discharge(AdmissionId id) {
            Admission admission = admission(id);
            if (!admission.isActive()) {
                return;
            }
            WardId ward = admission.currentWard();
            BedId bed = admission.currentBed();
            DischargeDisposition disposition =
                    random.nextInt(12) == 0 ? DischargeDisposition.OTHER_FACILITY : DischargeDisposition.HOME;
            s.admissions()
                    .discharge(
                            admission.attendingDoctorId(),
                            IdempotencyKey.random(),
                            new DischargePatient(id, admission.version(), disposition, "Follow-up in clinic", true));
            free.get(ward).add(bed);
        }

        private BedId take(WardId ward) {
            Set<BedId> beds = free.get(ward);
            if (beds.isEmpty()) {
                return null;
            }
            BedId bed = beds.iterator().next();
            beds.remove(bed);
            return bed;
        }

        private Admission admission(AdmissionId id) {
            return s.admissionRepository().findById(id).orElseThrow();
        }

        private ProcedureOrder order(ProcedureOrderId id) {
            return s.orderRepository().findById(id).orElseThrow();
        }
    }
}
