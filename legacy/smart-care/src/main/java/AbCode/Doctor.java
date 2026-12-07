package AbCode;

public class Doctor extends Person {
	private String specialization;
	
	public Doctor(int ID, String name, String address, String residentialStatus, String specialization) {
		super(ID, name, address, residentialStatus);
		this.specialization = specialization;
	}
	
	public String Get_Specialization() {
		return specialization;
	}
	
	@Override
	public String getData() {
		return "Doctor -> " + super.getData() +
				", Specialization: " + specialization;
	}
}