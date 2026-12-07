package AbCode;

public class Nurse extends Person {
	private String shift;
	
	public Nurse(int ID, String name, String address, String residentialStatus, String shift) {
		super(ID, name, address, residentialStatus);
		this.shift = shift;
	}
	
	public String Get_Shift() {
		return shift;
	}
	
	@Override
	public String getData() {
		return "Nurse -> " + super.getData() +
				", Shift: " + shift;
	}
}