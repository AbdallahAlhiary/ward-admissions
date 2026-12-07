package AbCode;

public class HospitalProxy implements IManage {
	private String role;
	private HospitalSystem system;
	
	public HospitalProxy(String role) {
		this.role = role;
		system = HospitalSystem.Get_Instance();
	}
	
	private boolean Is_Admin() {
		return role.equals("Admin");
	}
	
	private boolean Is_Doctor() {
		return role.equals("Doctor");
	}
	
	private boolean Is_Nurse() {
		return role.equals("Nurse");
	}
	
	@Override
	public boolean addPatient(Patient patient) {
		if (Is_Admin() || Is_Nurse()) {
			return system.addPatient(patient);
		}
		
		return false;
	}
	
	@Override
	public boolean addDoctor(Doctor doctor) {
		if (Is_Admin()) {
			return system.addDoctor(doctor);
		}
		
		return false;
	}
	
	@Override
	public boolean addNurse(Nurse nurse) {
		if (Is_Admin()) {
			return system.addNurse(nurse);
		}
		
		return false;
	}
	
	@Override
	public boolean addAdmin(Admin admin) {
		if (Is_Admin()) {
			return system.addAdmin(admin);
		}
		
		return false;
	}
	
	@Override
	public boolean addSection(Section section) {
		if (Is_Admin()) {
			return system.addSection(section);
		}
		
		return false;
	}
	
	@Override
	public boolean addRoom(int sectionId, Room room) {
		if (Is_Admin()) {
			return system.addRoom(sectionId, room);
		}
		
		return false;
	}
	
	@Override
	public boolean addMedicalProcedure(MedicalProcedure procedure) {
		if (Is_Admin()) {
			return system.addMedicalProcedure(procedure);
		}
		
		return false;
	}
	
	@Override
	public boolean admitPatient(int patientId, int doctorId, int roomNo, Date startDate, Date endDate) {
		if (Is_Doctor()) {
			return system.admitPatient(patientId, doctorId, roomNo, startDate, endDate);
		}
		
		return false;
	}
	
	@Override
	public boolean dischargePatient(int admissionId) {
		if (Is_Doctor()) {
			return system.dischargePatient(admissionId);
		}
		
		return false;
	}
	
	@Override
	public boolean extendAdmission(int admissionId, Date newEndDate) {
		if (Is_Doctor()) {
			return system.extendAdmission(admissionId, newEndDate);
		}
		
		return false;
	}
	
	@Override
	public boolean addProcedureToAdmission(int admissionId, int procedureId) {
		if (Is_Doctor()) {
			return system.addProcedureToAdmission(admissionId, procedureId);
		}
		
		return false;
	}
	
	@Override
	public boolean markProcedureDone(int admissionId, int procedureId) {
		if (Is_Nurse()) {
			return system.markProcedureDone(admissionId, procedureId);
		}
		
		return false;
	}
	
	@Override
	public String viewPatientHistory(int patientId) {
		if (Is_Doctor() || Is_Nurse()) {
			return system.viewPatientHistory(patientId);
		}
		
		return "Access denied.";
	}
	
	@Override
	public String viewProcedures(int admissionId) {
		if (Is_Doctor() || Is_Nurse()) {
			return system.viewProcedures(admissionId);
		}
		
		return "Access denied.";
	}
	
	@Override
	public boolean generateReport(ReportTemplate report, String fileName) {
		if (Is_Admin()) {
			return system.generateReport(report, fileName);
		}
		
		return false;
	}
	
	@Override
	public void printData(String type) {
		if (Is_Admin()) {
			system.printData(type);
		}
		else {
			System.out.println("Access denied.");
		}
	}
}