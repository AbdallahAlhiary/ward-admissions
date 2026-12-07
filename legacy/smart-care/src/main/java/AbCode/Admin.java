package AbCode;

public class Admin extends Person {
	private String username;
	
	public Admin(int ID, String name, String address, String residentialStatus, String username) {
		super(ID, name, address, residentialStatus);
		this.username = username;
	}
	
	public String Get_Username() {
		return username;
	}
	
	@Override
	public String getData() {
		return "Admin -> " + super.getData() +
				", Username: " + username;
	}
}