package AbCode;

public class MedicalProcedure {
	private int procedureId;
	private String name;
	private String type;
	private String status;
	
	public MedicalProcedure(int procedureId, String name, String type) {
		this.procedureId = procedureId;
		this.name = name;
		this.type = type;
		this.status = "Required";
	}
	
	public int Get_ID() {
		return procedureId;
	}
	
	public String Get_Name() {
		return name;
	}
	
	public String Get_Type() {
		return type;
	}
	
	public void Mark_Done() {
		status = "Done";
	}
	
	public String getData() {
		return "Procedure ID: " + procedureId +
				", Name: " + name +
				", Type: " + type +
				", Status: " + status;
	}
}