package AbCode;

import java.util.ArrayList;

public class Patient extends Person {
	private ArrayList<String> history;
	
	public Patient(int ID, String name, String address, String residentialStatus) {
		super(ID, name, address, residentialStatus);
		history = new ArrayList<String>();
	}
	
	public void Add_History(String note) {
		history.add(note);
	}
	
	public String Get_History() {
		String data = "";
		
		if (history.size() == 0) {
			return "No patient history found.";
		}
		
		for (String item : history) {
			data += item + "\n";
		}
		
		return data;
	}
	
	@Override
	public String getData() {
		return "Patient -> " + super.getData();
	}
}