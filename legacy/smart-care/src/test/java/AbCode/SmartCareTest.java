package AbCode;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

public class SmartCareTest {
	static HospitalProxy admin;
	static HospitalProxy nurse;
	static HospitalProxy doctor;
	
	@BeforeAll
	public static void setUpBeforeClass() {
		admin = new HospitalProxy("Admin");
		nurse = new HospitalProxy("Nurse");
		doctor = new HospitalProxy("Doctor");
		
		Doctor doctor1 = new Doctor(10, "Sami", "Amman", "", "Cardiology");
		doctor1.Set_Jordanian_Info("1000", "2000");
		admin.addDoctor(doctor1);
		
		Patient patient1 = new Patient(1, "Ahmad", "Amman", "");
		patient1.Set_Jordanian_Info("1111", "2222");
		nurse.addPatient(patient1);
		
		Section section1 = new Section(1, "Emergency");
		admin.addSection(section1);
		admin.addRoom(1, new Room(101, "Private", 1));
		
		// Data used for medical procedure tests
		Doctor doctor2 = new Doctor(20, "Omar", "Zarqa", "", "General");
		doctor2.Set_Jordanian_Info("3333", "4444");
		admin.addDoctor(doctor2);
		
		Patient patient2 = new Patient(30, "Khaled", "Irbid", "");
		patient2.Set_Jordanian_Info("5555", "6666");
		nurse.addPatient(patient2);
		
		Section section2 = new Section(2, "Internal");
		admin.addSection(section2);
		admin.addRoom(2, new Room(201, "Shared", 2));
		
		MedicalProcedure procedure1 = new MedicalProcedure(100, "Blood Test", "Lab Test");
		admin.addMedicalProcedure(procedure1);
		
		doctor.admitPatient(30, 20, 201, new Date(1, 6, 2026), new Date(5, 6, 2026));
		doctor.addProcedureToAdmission(1, 100);
	}
	
	@Test
	public void TC1_Add_New_Patient() {
		Patient patient = new Patient(2, "Ali", "Amman", "");
		patient.Set_Jordanian_Info("7777", "8888");
		
		boolean result = nurse.addPatient(patient);
		
		assertTrue(result);
	}
	
	@Test
	public void TC2_Add_Duplicate_Patient() {
		Patient patient = new Patient(1, "Ahmad", "Amman", "");
		patient.Set_Jordanian_Info("1111", "2222");
		
		boolean result = nurse.addPatient(patient);
		
		assertFalse(result);
	}
	
	@Test
	public void TC3_View_New_Patient_History() {
		String history = nurse.viewPatientHistory(1);
		
		assertEquals("No patient history found.", history);
	}
	
	@Test
	public void TC4_Admit_Patient_Successfully() {
		Patient patient = new Patient(4, "Hani", "Salt", "");
		patient.Set_Jordanian_Info("9000", "9001");
		nurse.addPatient(patient);
		
		Section section = new Section(4, "Surgery");
		admin.addSection(section);
		admin.addRoom(4, new Room(401, "Private", 1));
		
		boolean result = doctor.admitPatient(4, 10, 401, new Date(2, 6, 2026), new Date(6, 6, 2026));
		
		assertTrue(result);
	}
	
	@Test
	public void TC5_Admit_Wrong_Patient_ID() {
		Section section = new Section(5, "Children");
		admin.addSection(section);
		admin.addRoom(5, new Room(501, "Private", 1));
		
		boolean result = doctor.admitPatient(99, 10, 501, new Date(2, 6, 2026), new Date(6, 6, 2026));
		
		assertFalse(result);
	}
	
	@Test
	public void TC6_Admit_To_Full_Room() {
		Patient patient1 = new Patient(61, "Fadi", "Amman", "");
		patient1.Set_Jordanian_Info("6100", "6101");
		nurse.addPatient(patient1);
		
		Patient patient2 = new Patient(62, "Laith", "Amman", "");
		patient2.Set_Jordanian_Info("6200", "6201");
		nurse.addPatient(patient2);
		
		Section section = new Section(6, "ICU");
		admin.addSection(section);
		admin.addRoom(6, new Room(601, "Private", 1));
		
		doctor.admitPatient(61, 10, 601, new Date(3, 6, 2026), new Date(7, 6, 2026));
		boolean result = doctor.admitPatient(62, 10, 601, new Date(3, 6, 2026), new Date(7, 6, 2026));
		
		assertFalse(result);
	}
	
	@Test
	public void TC7_Add_Procedure_To_Admission() {
		MedicalProcedure procedure = new MedicalProcedure(101, "X-Ray", "Radiology");
		admin.addMedicalProcedure(procedure);
		
		boolean result = doctor.addProcedureToAdmission(1, 101);
		
		assertTrue(result);
	}
	
	@Test
	public void TC8_Mark_Procedure_Done() {
		boolean result = nurse.markProcedureDone(1, 100);
		
		assertTrue(result);
	}
	
	@Test
	public void TC9_Mark_Wrong_Procedure_ID() {
		boolean result = nurse.markProcedureDone(1, 999);
		
		assertFalse(result);
	}
}