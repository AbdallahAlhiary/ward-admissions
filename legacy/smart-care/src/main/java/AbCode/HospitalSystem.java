package AbCode;

import java.util.ArrayList;
import java.io.FileWriter;
import java.io.IOException;

public class HospitalSystem implements IManage {
	private static HospitalSystem instance;
	
	private ArrayList<Patient> patients;
	private ArrayList<Doctor> doctors;
	private ArrayList<Nurse> nurses;
	private ArrayList<Admin> admins;
	private ArrayList<Section> sections;
	private ArrayList<Admission> admissions;
	private ArrayList<MedicalProcedure> medicalProcedures;
	
	private HospitalSystem() {
		patients = new ArrayList<Patient>();
		doctors = new ArrayList<Doctor>();
		nurses = new ArrayList<Nurse>();
		admins = new ArrayList<Admin>();
		sections = new ArrayList<Section>();
		admissions = new ArrayList<Admission>();
		medicalProcedures = new ArrayList<MedicalProcedure>();
	}
	
	public static HospitalSystem Get_Instance() {
		if (instance == null) {
			instance = new HospitalSystem();
		}
		
		return instance;
	}
	
	@Override
	public boolean addPatient(Patient patient) {
		if (Find_Patient(patient.Get_ID()) != null) {
			return false;
		}
		
		patients.add(patient);
		return true;
	}
	
	@Override
	public boolean addDoctor(Doctor doctor) {
		if (Find_Doctor(doctor.Get_ID()) != null) {
			return false;
		}
		
		doctors.add(doctor);
		return true;
	}
	
	@Override
	public boolean addNurse(Nurse nurse) {
		if (Find_Nurse(nurse.Get_ID()) != null) {
			return false;
		}
		
		nurses.add(nurse);
		return true;
	}
	
	@Override
	public boolean addAdmin(Admin admin) {
		if (Find_Admin(admin.Get_ID()) != null) {
			return false;
		}
		
		admins.add(admin);
		return true;
	}
	
	@Override
	public boolean addSection(Section section) {
		if (Find_Section(section.Get_ID()) != null) {
			return false;
		}
		
		sections.add(section);
		return true;
	}
	
	@Override
	public boolean addRoom(int sectionId, Room room) {
		Section section = Find_Section(sectionId);
		
		if (section == null) {
			return false;
		}
		
		if (Find_Room(room.Get_Room_No()) != null) {
			return false;
		}
		
		section.Add_Room(room);
		return true;
	}
	
	@Override
	public boolean addMedicalProcedure(MedicalProcedure procedure) {
		if (Find_Medical_Procedure(procedure.Get_ID()) != null) {
			return false;
		}
		
		medicalProcedures.add(procedure);
		return true;
	}
	
	@Override
	public boolean admitPatient(int patientId, int doctorId, int roomNo, Date startDate, Date endDate) {
		Patient patient = Find_Patient(patientId);
		Doctor doctor = Find_Doctor(doctorId);
		Room room = Find_Room(roomNo);
		
		if (patient == null || doctor == null || room == null) {
			return false;
		}
		
		if (room.Add_Patient(patient) == false) {
			return false;
		}
		
		int admissionId = admissions.size() + 1;
		Admission admission = new Admission(admissionId, patient, doctor, room, startDate, endDate);
		admissions.add(admission);
		
		return true;
	}
	
	@Override
	public boolean dischargePatient(int admissionId) {
		Admission admission = Find_Admission(admissionId);
		
		if (admission == null) {
			return false;
		}
		
		if (admission.Get_Status().equals("Discharged")) {
			return false;
		}
		
		admission.Discharge();
		return true;
	}
	
	@Override
	public boolean extendAdmission(int admissionId, Date newEndDate) {
		Admission admission = Find_Admission(admissionId);
		
		if (admission == null) {
			return false;
		}
		
		if (admission.Get_Status().equals("Discharged")) {
			return false;
		}
		
		admission.Extend_Admission(newEndDate);
		return true;
	}
	
	@Override
	public boolean addProcedureToAdmission(int admissionId, int procedureId) {
		Admission admission = Find_Admission(admissionId);
		MedicalProcedure procedure = Find_Medical_Procedure(procedureId);
		
		if (admission == null || procedure == null) {
			return false;
		}
		
		if (admission.Get_Status().equals("Discharged")) {
			return false;
		}
		
		MedicalProcedure requiredProcedure = new MedicalProcedure(
				procedure.Get_ID(),
				procedure.Get_Name(),
				procedure.Get_Type()
		);
		
		admission.Add_Procedure(requiredProcedure);
		return true;
	}
	
	@Override
	public boolean markProcedureDone(int admissionId, int procedureId) {
		Admission admission = Find_Admission(admissionId);
		
		if (admission == null) {
			return false;
		}
		
		return admission.Mark_Procedure_Done(procedureId);
	}
	
	@Override
	public String viewPatientHistory(int patientId) {
		Patient patient = Find_Patient(patientId);
		
		if (patient == null) {
			return "Patient not found.";
		}
		
		return patient.Get_History();
	}
	
	@Override
	public String viewProcedures(int admissionId) {
		Admission admission = Find_Admission(admissionId);
		
		if (admission == null) {
			return "Admission not found.";
		}
		
		return admission.Get_Procedures();
	}
	
	@Override
	public boolean generateReport(ReportTemplate report, String fileName) {
		if (report == null) {
			return false;
		}
		
		return saveToFile(fileName, report.Generate_Report());
	}
	
	@Override
	public void printData(String type) {
		System.out.println(Get_Data(type));
	}
	
	public String Get_Data(String type) {
		String data = "";
		
		if (type.equals("patients")) {
			for (Patient patient : patients) {
				data += patient.getData() + "\n";
			}
		}
		else if (type.equals("doctors")) {
			for (Doctor doctor : doctors) {
				data += doctor.getData() + "\n";
			}
		}
		else if (type.equals("nurses")) {
			for (Nurse nurse : nurses) {
				data += nurse.getData() + "\n";
			}
		}
		else if (type.equals("admins")) {
			for (Admin admin : admins) {
				data += admin.getData() + "\n";
			}
		}
		else if (type.equals("sections")) {
			for (Section section : sections) {
				data += section.getData() + "\n";
			}
		}
		else if (type.equals("rooms")) {
			for (Section section : sections) {
				data += section.getData() + "\n";
			}
		}
		else if (type.equals("admissions")) {
			for (Admission admission : admissions) {
				data += admission.getData() + "\n";
			}
		}
		else if (type.equals("procedures")) {
			for (MedicalProcedure procedure : medicalProcedures) {
				data += procedure.getData() + "\n";
			}
		}
		else if (type.equals("all")) {
			data += "Patients:\n" + Get_Data("patients") + "\n";
			data += "Doctors:\n" + Get_Data("doctors") + "\n";
			data += "Nurses:\n" + Get_Data("nurses") + "\n";
			data += "Admins:\n" + Get_Data("admins") + "\n";
			data += "Sections and Rooms:\n" + Get_Data("sections") + "\n";
			data += "Admissions:\n" + Get_Data("admissions") + "\n";
			data += "Medical Procedures:\n" + Get_Data("procedures") + "\n";
		}
		else {
			data = "Invalid data type.";
		}
		
		if (data.equals("")) {
			data = "No data found.";
		}
		
		return data;
	}
	
	public String Get_Report_Content(String type) {
		String content = "";
		
		if (type.equals("patients")) {
			content += "Number of patients: " + patients.size() + "\n\n";
			content += Get_Data("patients");
		}
		else if (type.equals("rooms")) {
			content += "Rooms are listed under their sections.\n\n";
			content += Get_Data("sections");
		}
		else if (type.equals("sections")) {
			content += "Number of sections: " + sections.size() + "\n\n";
			content += Get_Data("sections");
		}
		else if (type.equals("procedures")) {
			content += "Number of medical procedures: " + medicalProcedures.size() + "\n\n";
			content += Get_Data("procedures");
		}
		else {
			content += Get_Data(type);
		}
		
		return content;
	}
	
	public boolean saveToFile(String fileName, String data) {
		try {
			FileWriter writer = new FileWriter(fileName);
			writer.write(data);
			writer.close();
			return true;
		}
		catch (IOException e) {
			return false;
		}
	}
	
	public void saveSystemData() {
		saveToFile("patients.txt", Get_Data("patients"));
		saveToFile("doctors.txt", Get_Data("doctors"));
		saveToFile("nurses.txt", Get_Data("nurses"));
		saveToFile("admins.txt", Get_Data("admins"));
		saveToFile("sections.txt", Get_Data("sections"));
		saveToFile("admissions.txt", Get_Data("admissions"));
		saveToFile("medical_procedures.txt", Get_Data("procedures"));
	}
	
	private Patient Find_Patient(int patientId) {
		for (Patient patient : patients) {
			if (patient.Get_ID() == patientId) {
				return patient;
			}
		}
		
		return null;
	}
	
	private Doctor Find_Doctor(int doctorId) {
		for (Doctor doctor : doctors) {
			if (doctor.Get_ID() == doctorId) {
				return doctor;
			}
		}
		
		return null;
	}
	
	private Nurse Find_Nurse(int nurseId) {
		for (Nurse nurse : nurses) {
			if (nurse.Get_ID() == nurseId) {
				return nurse;
			}
		}
		
		return null;
	}
	
	private Admin Find_Admin(int adminId) {
		for (Admin admin : admins) {
			if (admin.Get_ID() == adminId) {
				return admin;
			}
		}
		
		return null;
	}
	
	private Section Find_Section(int sectionId) {
		for (Section section : sections) {
			if (section.Get_ID() == sectionId) {
				return section;
			}
		}
		
		return null;
	}
	
	private Room Find_Room(int roomNo) {
		for (Section section : sections) {
			Room room = section.Get_Room(roomNo);
			
			if (room != null) {
				return room;
			}
		}
		
		return null;
	}
	
	private Admission Find_Admission(int admissionId) {
		for (Admission admission : admissions) {
			if (admission.Get_ID() == admissionId) {
				return admission;
			}
		}
		
		return null;
	}
	
	private MedicalProcedure Find_Medical_Procedure(int procedureId) {
		for (MedicalProcedure procedure : medicalProcedures) {
			if (procedure.Get_ID() == procedureId) {
				return procedure;
			}
		}
		
		return null;
	}
}