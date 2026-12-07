package AbCode;

import java.util.ArrayList;

public class Admission {
	private int admissionId;
	private Patient patient;
	private Doctor doctor;
	private Room room;
	private Date startDate;
	private Date endDate;
	private String status;
	private ArrayList<MedicalProcedure> procedures;
	
	public Admission(int admissionId, Patient patient, Doctor doctor, Room room, Date startDate, Date endDate) {
		this.admissionId = admissionId;
		this.patient = patient;
		this.doctor = doctor;
		this.room = room;
		this.startDate = startDate;
		this.endDate = endDate;
		this.status = "Admitted";
		procedures = new ArrayList<MedicalProcedure>();
		
		patient.Add_History("Admitted by Dr. " + doctor.Get_Name() +
				" in Room " + room.Get_Room_No() +
				" from " + startDate.Get_Date() +
				" to " + endDate.Get_Date());
	}
	
	public int Get_ID() {
		return admissionId;
	}
	
	public String Get_Status() {
		return status;
	}
	
	public void Extend_Admission(Date newEndDate) {
		endDate = newEndDate;
		patient.Add_History("Admission extended to " + newEndDate.Get_Date());
	}
	
	public void Discharge() {
		status = "Discharged";
		room.Remove_Patient(patient);
		patient.Add_History("Discharged from Room " + room.Get_Room_No());
	}
	
	public void Add_Procedure(MedicalProcedure procedure) {
		procedures.add(procedure);
		patient.Add_History("Required procedure added: " + procedure.Get_Name());
	}
	
	public boolean Mark_Procedure_Done(int procedureId) {
		for (MedicalProcedure procedure : procedures) {
			if (procedure.Get_ID() == procedureId) {
				procedure.Mark_Done();
				patient.Add_History("Procedure done: " + procedure.Get_Name());
				return true;
			}
		}
		
		return false;
	}
	
	public String Get_Procedures() {
		String data = "";
		
		if (procedures.size() == 0) {
			return "No procedures found.";
		}
		
		for (MedicalProcedure procedure : procedures) {
			data += procedure.getData() + "\n";
		}
		
		return data;
	}
	
	public String getData() {
		return "Admission ID: " + admissionId +
				", Patient: " + patient.Get_Name() +
				", Doctor: " + doctor.Get_Name() +
				", Room: " + room.Get_Room_No() +
				", Start Date: " + startDate.Get_Date() +
				", End Date: " + endDate.Get_Date() +
				", Status: " + status + "\n" +
				"Procedures:\n" + Get_Procedures();
	}
}