package AbCode;

import java.util.Scanner;

public class Main {
	static Scanner input = new Scanner(System.in);
	
	public static void main(String[] args) {
		int choice = 0;
		
		do {
			System.out.println("\n===== Smart Care System =====");
			System.out.println("1. Doctor");
			System.out.println("2. Nurse");
			System.out.println("3. Admin");
			System.out.println("4. Exit");
			System.out.print("Choose role: ");
			choice = readInt();
			
			if (choice == 1) {
				doctorMenu();
			}
			else if (choice == 2) {
				nurseMenu();
			}
			else if (choice == 3) {
				adminMenu();
			}
			else if (choice == 4) {
				System.out.println("System closed.");
			}
			else {
				System.out.println("Invalid choice.");
			}
			
		} while (choice != 4);
	}
	
	public static void doctorMenu() {
		HospitalProxy doctor = new HospitalProxy("Doctor");
		int choice = 0;
		
		do {
			System.out.println("\n===== Doctor Menu =====");
			System.out.println("1. Admit Patient");
			System.out.println("2. Discharge Patient");
			System.out.println("3. Extend Admission");
			System.out.println("4. Add Procedure To Admission");
			System.out.println("5. View Patient History");
			System.out.println("6. View Required Procedures");
			System.out.println("7. Back");
			System.out.print("Choose: ");
			choice = readInt();
			
			if (choice == 1) {
				System.out.print("Patient ID: ");
				int patientId = readInt();
				
				System.out.print("Doctor ID: ");
				int doctorId = readInt();
				
				System.out.print("Room No: ");
				int roomNo = readInt();
				
				System.out.println("Start Date:");
				Date startDate = readDate();
				
				System.out.println("End Date:");
				Date endDate = readDate();
				
				printResult(doctor.admitPatient(patientId, doctorId, roomNo, startDate, endDate));
			}
			else if (choice == 2) {
				System.out.print("Admission ID: ");
				int admissionId = readInt();
				
				printResult(doctor.dischargePatient(admissionId));
			}
			else if (choice == 3) {
				System.out.print("Admission ID: ");
				int admissionId = readInt();
				
				System.out.println("New End Date:");
				Date newEndDate = readDate();
				
				printResult(doctor.extendAdmission(admissionId, newEndDate));
			}
			else if (choice == 4) {
				System.out.print("Admission ID: ");
				int admissionId = readInt();
				
				System.out.print("Procedure ID: ");
				int procedureId = readInt();
				
				printResult(doctor.addProcedureToAdmission(admissionId, procedureId));
			}
			else if (choice == 5) {
				System.out.print("Patient ID: ");
				int patientId = readInt();
				
				System.out.println(doctor.viewPatientHistory(patientId));
			}
			else if (choice == 6) {
				System.out.print("Admission ID: ");
				int admissionId = readInt();
				
				System.out.println(doctor.viewProcedures(admissionId));
			}
			else if (choice == 7) {
				System.out.println("Back to main menu.");
			}
			else {
				System.out.println("Invalid choice.");
			}
			
		} while (choice != 7);
	}
	
	public static void nurseMenu() {
		HospitalProxy nurse = new HospitalProxy("Nurse");
		int choice = 0;
		
		do {
			System.out.println("\n===== Nurse Menu =====");
			System.out.println("1. Insert Patient Info");
			System.out.println("2. View Patient History");
			System.out.println("3. View Required Procedures");
			System.out.println("4. Mark Procedure As Done");
			System.out.println("5. Back");
			System.out.print("Choose: ");
			choice = readInt();
			
			if (choice == 1) {
				Patient patient = readPatient();
				printResult(nurse.addPatient(patient));
			}
			else if (choice == 2) {
				System.out.print("Patient ID: ");
				int patientId = readInt();
				
				System.out.println(nurse.viewPatientHistory(patientId));
			}
			else if (choice == 3) {
				System.out.print("Admission ID: ");
				int admissionId = readInt();
				
				System.out.println(nurse.viewProcedures(admissionId));
			}
			else if (choice == 4) {
				System.out.print("Admission ID: ");
				int admissionId = readInt();
				
				System.out.print("Procedure ID: ");
				int procedureId = readInt();
				
				printResult(nurse.markProcedureDone(admissionId, procedureId));
			}
			else if (choice == 5) {
				System.out.println("Back to main menu.");
			}
			else {
				System.out.println("Invalid choice.");
			}
			
		} while (choice != 5);
	}
	
	public static void adminMenu() {
		HospitalProxy admin = new HospitalProxy("Admin");
		int choice = 0;
		
		do {
			System.out.println("\n===== Admin Menu =====");
			System.out.println("1. Add Doctor");
			System.out.println("2. Add Nurse");
			System.out.println("3. Add Admin");
			System.out.println("4. Add Section");
			System.out.println("5. Add Room");
			System.out.println("6. Add Medical Procedure");
			System.out.println("7. Generate Report");
			System.out.println("8. Print Data");
			System.out.println("9. Save System Data");
			System.out.println("10. Back");
			System.out.print("Choose: ");
			choice = readInt();
			
			if (choice == 1) {
				Doctor doctor = readDoctor();
				printResult(admin.addDoctor(doctor));
			}
			else if (choice == 2) {
				Nurse nurse = readNurse();
				printResult(admin.addNurse(nurse));
			}
			else if (choice == 3) {
				Admin newAdmin = readAdmin();
				printResult(admin.addAdmin(newAdmin));
			}
			else if (choice == 4) {
				System.out.print("Section ID: ");
				int sectionId = readInt();
				
				System.out.print("Section Name: ");
				String name = readString();
				
				Section section = new Section(sectionId, name);
				printResult(admin.addSection(section));
			}
			else if (choice == 5) {
				System.out.print("Section ID: ");
				int sectionId = readInt();
				
				System.out.print("Room No: ");
				int roomNo = readInt();
				
				System.out.print("Room Type: ");
				String type = readString();
				
				System.out.print("Capacity (1, 2, or 4): ");
				int capacity = readInt();
				
				Room room = new Room(roomNo, type, capacity);
				printResult(admin.addRoom(sectionId, room));
			}
			else if (choice == 6) {
				MedicalProcedure procedure = readMedicalProcedure();
				printResult(admin.addMedicalProcedure(procedure));
			}
			else if (choice == 7) {
				generateReportMenu(admin);
			}
			else if (choice == 8) {
				System.out.print("Enter data type (patients/doctors/nurses/admins/sections/rooms/admissions/procedures/all): ");
				String type = readString();
				
				admin.printData(type);
			}
			else if (choice == 9) {
				HospitalSystem.Get_Instance().saveSystemData();
				System.out.println("System data saved to files.");
			}
			else if (choice == 10) {
				System.out.println("Back to main menu.");
			}
			else {
				System.out.println("Invalid choice.");
			}
			
		} while (choice != 10);
	}
	
	public static Patient readPatient() {
		System.out.print("Patient ID: ");
		int ID = readInt();
		
		System.out.print("Name: ");
		String name = readString();
		
		System.out.print("Address: ");
		String address = readString();
		
		Patient patient = new Patient(ID, name, address, "");
		setResidentialInfo(patient);
		
		return patient;
	}
	
	public static Doctor readDoctor() {
		System.out.print("Doctor ID: ");
		int ID = readInt();
		
		System.out.print("Name: ");
		String name = readString();
		
		System.out.print("Address: ");
		String address = readString();
		
		System.out.print("Specialization: ");
		String specialization = readString();
		
		Doctor doctor = new Doctor(ID, name, address, "", specialization);
		setResidentialInfo(doctor);
		
		return doctor;
	}
	
	public static Nurse readNurse() {
		System.out.print("Nurse ID: ");
		int ID = readInt();
		
		System.out.print("Name: ");
		String name = readString();
		
		System.out.print("Address: ");
		String address = readString();
		
		System.out.print("Shift: ");
		String shift = readString();
		
		Nurse nurse = new Nurse(ID, name, address, "", shift);
		setResidentialInfo(nurse);
		
		return nurse;
	}
	
	public static Admin readAdmin() {
		System.out.print("Admin ID: ");
		int ID = readInt();
		
		System.out.print("Name: ");
		String name = readString();
		
		System.out.print("Address: ");
		String address = readString();
		
		System.out.print("Username: ");
		String username = readString();
		
		Admin admin = new Admin(ID, name, address, "", username);
		setResidentialInfo(admin);
		
		return admin;
	}
	
	public static void setResidentialInfo(Person person) {
		System.out.println("Residential Status:");
		System.out.println("1. Jordanian");
		System.out.println("2. Non-Jordanian");
		System.out.print("Choose: ");
		int choice = readInt();
		
		if (choice == 1) {
			System.out.print("National No: ");
			String nationalNo = readString();
			
			System.out.print("ID Card No: ");
			String idCardNo = readString();
			
			person.Set_Jordanian_Info(nationalNo, idCardNo);
		}
		else {
			System.out.print("Residential No: ");
			String residentialNo = readString();
			
			System.out.print("Nationality: ");
			String nationality = readString();
			
			person.Set_NonJordanian_Info(residentialNo, nationality);
		}
	}
	
	public static MedicalProcedure readMedicalProcedure() {
		System.out.print("Procedure ID: ");
		int ID = readInt();
		
		System.out.print("Procedure Name: ");
		String name = readString();
		
		System.out.print("Procedure Type: ");
		String type = readString();
		
		return new MedicalProcedure(ID, name, type);
	}
	
	public static Date readDate() {
		System.out.print("Day: ");
		int day = readInt();
		
		System.out.print("Month: ");
		int month = readInt();
		
		System.out.print("Year: ");
		int year = readInt();
		
		return new Date(day, month, year);
	}
	
	public static void generateReportMenu(HospitalProxy admin) {
		System.out.println("\nReport Type:");
		System.out.println("1. Patients");
		System.out.println("2. Rooms");
		System.out.println("3. Sections");
		System.out.println("4. Medical Procedures");
		System.out.print("Choose: ");
		int reportChoice = readInt();
		
		String type = "";
		
		if (reportChoice == 1) {
			type = "patients";
		}
		else if (reportChoice == 2) {
			type = "rooms";
		}
		else if (reportChoice == 3) {
			type = "sections";
		}
		else if (reportChoice == 4) {
			type = "procedures";
		}
		else {
			System.out.println("Invalid report type.");
			return;
		}
		
		System.out.println("\nFile Type:");
		System.out.println("1. Text");
		System.out.println("2. XML");
		System.out.print("Choose: ");
		int fileChoice = readInt();
		
		System.out.print("Admin Name: ");
		String adminName = readString();
		
		System.out.println("Report Date:");
		Date reportDate = readDate();
		
		String title = type + " report";
		String summary = "This report contains " + type + " information.";
		String content = HospitalSystem.Get_Instance().Get_Report_Content(type);
		
		ReportTemplate report;
		String fileName;
		
		if (fileChoice == 1) {
			report = new TextReport(title, summary, content, reportDate, adminName);
			fileName = type + "_report.txt";
		}
		else if (fileChoice == 2) {
			report = new XmlReport(title, summary, content, reportDate, adminName);
			fileName = type + "_report.xml";
		}
		else {
			System.out.println("Invalid file type.");
			return;
		}
		
		printResult(admin.generateReport(report, fileName));
	}
	
	public static int readInt() {
		int number = input.nextInt();
		input.nextLine();
		return number;
	}
	
	public static String readString() {
		return input.nextLine();
	}
	
	public static void printResult(boolean result) {
		if (result) {
			System.out.println("Operation completed successfully.");
		}
		else {
			System.out.println("Operation failed.");
		}
	}
}