package AbCode;

public abstract class Person {
	protected int ID;
	protected String name;
	protected String address;
	protected String residentialStatus;

	protected String nationalNo;      // for Jordanian
	protected String idCardNo;        // for Jordanian
	protected String residentialNo;   // for non-Jordanian
	protected String nationality;     // for non-Jordanian
	
	public Person(int ID, String name, String address, String residentialStatus) {
		this.ID = ID;
		this.name = name;
		this.address = address;
		this.residentialStatus = residentialStatus;
		
		nationalNo = "";
		idCardNo = "";
		residentialNo = "";
		nationality = "";
	}
	
	public void Set_Jordanian_Info(String nationalNo, String idCardNo) {
		this.nationalNo = nationalNo;
		this.idCardNo = idCardNo;
		this.residentialStatus = "Jordanian";
	}
	
	public void Set_NonJordanian_Info(String residentialNo, String nationality) {
		this.residentialNo = residentialNo;
		this.nationality = nationality;
		this.residentialStatus = "Non-Jordanian";
	}
	
	public int Get_ID() {
		return ID;
	}
	
	public String Get_Name() {
		return name;
	}
	
	public String Get_Residential_Info() {
		if (residentialStatus.equals("Jordanian")) {
			return "National No: " + nationalNo + ", ID Card No: " + idCardNo;
		}
		else {
			return "Residential No: " + residentialNo + ", Nationality: " + nationality;
		}
	}
	
	public String getData() {
		return "ID: " + ID +
				", Name: " + name +
				", Address: " + address +
				", Residential Status: " + residentialStatus +
				", " + Get_Residential_Info();
	}
}