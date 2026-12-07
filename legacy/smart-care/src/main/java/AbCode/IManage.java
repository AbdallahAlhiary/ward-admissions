package AbCode;

public interface IManage {
	boolean addPatient(Patient patient);
	boolean addDoctor(Doctor doctor);
	boolean addNurse(Nurse nurse);
	boolean addAdmin(Admin admin);
	boolean addSection(Section section);
	boolean addRoom(int sectionId, Room room);
	boolean addMedicalProcedure(MedicalProcedure procedure);
	
	boolean admitPatient(int patientId, int doctorId, int roomNo, Date startDate, Date endDate);
	boolean dischargePatient(int admissionId);
	boolean extendAdmission(int admissionId, Date newEndDate);
	
	boolean addProcedureToAdmission(int admissionId, int procedureId);
	boolean markProcedureDone(int admissionId, int procedureId);
	
	String viewPatientHistory(int patientId);
	String viewProcedures(int admissionId);
	
	boolean generateReport(ReportTemplate report, String fileName);
	void printData(String type);
}