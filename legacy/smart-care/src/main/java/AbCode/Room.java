package AbCode;

import java.util.ArrayList;

public class Room {
	private int roomNo;
	private String type;
	private int capacity;
	private String status;
	private ArrayList<Patient> patients;
	
	public Room(int roomNo, String type, int capacity) {
		this.roomNo = roomNo;
		this.type = type;
		this.capacity = capacity;
		this.status = "Available";
		patients = new ArrayList<Patient>();
	}
	
	public int Get_Room_No() {
		return roomNo;
	}
	
	public boolean Is_Available() {
		return patients.size() < capacity;
	}
	
	public boolean Add_Patient(Patient patient) {
		if (Is_Available()) {
			patients.add(patient);
			
			if (patients.size() == capacity) {
				status = "Full";
			}
			else {
				status = "Available";
			}
			
			return true;
		}
		
		status = "Full";
		return false;
	}
	
	public boolean Remove_Patient(Patient patient) {
		if (patients.remove(patient)) {
			status = "Available";
			return true;
		}
		
		return false;
	}
	
	public String getData() {
		return "Room No: " + roomNo +
				", Type: " + type +
				", Capacity: " + capacity +
				", Status: " + status +
				", Current Patients: " + patients.size();
	}
}